package local.portkit.service;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import local.portkit.integration.DockerClient;
import local.portkit.integration.DockerMetrics;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

/** Volume snapshots, restore, reset and the list of data that outlived its server. */
@Service
public class SnapshotService {
    static final String LABEL="io.portkit.snapshot";
    static final String AUTO="io.portkit.snapshot-auto";
    static final int KEEP=3;
    static final String COPY_IMAGE="alpine:3.21";
    static final String PART="[a-z][a-z0-9_.-]{0,39}";
    private static final String STAGE="/to/.portkit-restore";
    // Copy next to the current files first. The old data is only removed once the copy is complete.
    static final String RESTORE="set -e; trap 'rm -rf "+STAGE+"' EXIT; rm -rf "+STAGE+"; mkdir "+STAGE+"; cp -a /from/. "+STAGE+"/; "
        +"find /to -mindepth 1 -maxdepth 1 ! -name .portkit-restore -exec rm -rf {} +; "
        +"find "+STAGE+" -mindepth 1 -maxdepth 1 -exec mv {} /to/ ';'";
    // The archive holds portkit-export.json first, then the volume as "data".
    static final String EXPORT="set -e; printf '%s' \"$1\" > /export/"+DataArchive.META+"; exec tar -czf - -C /export "+DataArchive.META+" data";
    static final String IMPORT="set -e; trap 'rm -rf "+STAGE+"' EXIT; rm -rf "+STAGE+"; mkdir "+STAGE+"; "
        +"tar -xzf - --numeric-owner -C "+STAGE+"; [ -d "+STAGE+"/data ]; "
        +"find /to -mindepth 1 -maxdepth 1 ! -name .portkit-restore -exec rm -rf {} +; "
        +"find "+STAGE+"/data -mindepth 1 -maxdepth 1 -exec mv {} /to/ ';'";
    // Their files depend on the processor type, unlike those of the other services.
    private static final Set<String> NATIVE=Set.of("postgres","pgvector","oracle","sqlserver");
    static final String RESET="find /to -mindepth 1 -maxdepth 1 -exec rm -rf {} +";
    private static final Pattern NAME=Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,39}");
    private static final Pattern VOLUME=Pattern.compile("portkit-snap-[0-9a-f]{12}-[a-z][A-Za-z0-9._-]{1,90}");
    private final ServerService servers;
    private final ProjectService projects;
    private final DockerClient docker;
    private final DockerMetrics metrics;
    private final ObjectMapper json;
    private final VolumePaths paths;
    Duration readyTimeout=Duration.ofMinutes(3);
    Path projectsRoot=ProjectFolders.ROOT;

    SnapshotService(ServerService servers,ProjectService projects,DockerClient docker,DockerMetrics metrics,
                    ObjectMapper json,VolumePaths paths) {
        this.servers=servers;
        this.projects=projects;
        this.docker=docker;
        this.metrics=metrics;
        this.json=json;
        this.paths=paths;
    }

    private ObjectNode server(String id) {
        if(id==null || !id.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid server ID.");
        var row=servers.list().get(id);
        if(row==null) throw new IllegalArgumentException("Server no longer exists. Refresh and try again.");
        return row;
    }

    private ObjectNode confirmed(String id,String typedPort) {
        var row=server(id);
        if(!row.get("port").asText().equals(typedPort))
            throw new IllegalArgumentException("Type the server port to confirm replacing its current data.");
        return row;
    }

    private String image(String id) {
        return docker.call("inspect","--type","container","--format","{{.Config.Image}}",id).strip();
    }

    private static String snapshotVolume(ObjectNode row,String name) {
        if(name==null || !NAME.matcher(name).matches())
            throw new IllegalArgumentException("Use up to 40 letters, digits, dots, dashes or underscores for a snapshot name.");
        return "portkit-snap-"+DockerClient.project(row.get("dir").asText()).substring("portkit-".length())
            +"-"+ServiceCatalog.volumePart(row)+"-"+name;
    }

    private String helper(String script,String... mounts) {
        var args=new ArrayList<>(List.of("run","--rm","--pull","never","--network","none"));
        for(String mount:mounts) { args.add("-v"); args.add(mount); }
        args.addAll(List.of(COPY_IMAGE,"sh","-c",script));
        return docker.call(args.toArray(String[]::new));
    }

    // Measured inside Docker, because its disk is often a virtual machine with its own limit.
    private void checkSpace(String... sources) { checkSpace(0,true,sources); }

    private void checkSpace(long bytes,boolean copy,String... sources) {
        try {
            long needed=65536+bytes/1024*11/10,free=Long.MAX_VALUE;
            for(String source:sources) {
                String[] kib=helper("du -sk /from | cut -f1; df -Pk /from | tail -1 | awk '{print $4}'",source+":/from:ro").strip().split("\\s+");
                if(copy) needed+=Long.parseLong(kib[0])*11/10;
                free=Math.min(free,Long.parseLong(kib[1]));
            }
            if(free<needed) throw new IllegalStateException("Docker needs about "+needed/1024+" MiB free for this copy and has "
                +free/1024+" MiB. Nothing was changed.");
        } catch(NumberFormatException|ArrayIndexOutOfBoundsException e) {
            throw new IllegalStateException("Cannot check Docker's free disk space. Nothing was changed.");
        }
    }

    private boolean exists(String volume) {
        return docker.call("volume","ls","-q","--filter","name="+volume).lines().anyMatch(volume::equals);
    }

    // Databases need a moment after start. Reporting success earlier would make the next seed or connection fail.
    private void awaitReady(String id) {
        for(long end=System.nanoTime()+readyTimeout.toNanos();;) {
            var row=servers.list().get(id);
            if(row==null || Set.of("exited","dead").contains(row.path("state").asText())) throw new IllegalStateException("The server stopped.");
            // Custom images have no health check.
            if(Set.of("","healthy").contains(row.path("health").asText())) return;
            if(System.nanoTime()>end) throw new IllegalStateException("The server is still starting.");
            try { Thread.sleep(500); }
            catch(InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for the server.",e);
            }
        }
    }

    /** Runs work on a stopped server and always starts it again if it was running. */
    private void whileStopped(ObjectNode row,Runnable work) {
        String id=row.get("id").asText(),state=row.path("state").asText();
        boolean running=!Set.of("exited","created").contains(state);
        if(running) servers.action(id,"stop");
        RuntimeException failure=null;
        servers.hold(id);
        try { work.run(); }
        catch(RuntimeException e) { failure=e; }
        finally { servers.release(id); }
        if(running) try { servers.action(id,"start"); awaitReady(id); }
        catch(RuntimeException e) {
            if(failure==null) throw new IllegalStateException("The data is ready, but the server is not ready again. Open its logs.",e);
            failure.addSuppressed(e);
        }
        if(failure!=null) throw failure;
    }

    public synchronized ArrayNode create(String id,String requestedName) {
        String name=requestedName==null || requestedName.isBlank()
            ? "snapshot-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) : requestedName.strip();
        var row=server(id);
        String target=snapshotVolume(row,name),source=servers.verifiedVolume(row),image=image(id);
        if(exists(target)) throw new IllegalArgumentException("A snapshot named "+name+" already exists. Choose another name.");
        docker.ensureImage(COPY_IMAGE);
        checkSpace(source);
        whileStopped(row,()->copy(row,source,target,name,image,false));
        return inventory();
    }

    private void copy(ObjectNode row,String source,String target,String name,String image,boolean automatic) {
        // No io.portkit.managed label: snapshots are not a server's live data.
        var args=new ArrayList<>(List.of("volume","create","--label",LABEL+"=true",
            "--label","io.portkit.snapshot-service="+ServiceCatalog.volumePart(row),
            "--label","io.portkit.snapshot-image="+image,
            "--label","io.portkit.snapshot-port="+row.get("port").asText(),
            "--label","io.portkit.snapshot-name="+name));
        if(automatic) args.addAll(List.of("--label",AUTO+"=true"));
        args.add(target);
        docker.call(args.toArray(String[]::new));
        try { helper("cp -a /from/. /to/",source+":/from:ro",target+":/to"); }
        catch(RuntimeException e) {
            try { docker.call("volume","rm",target); }
            catch(RuntimeException ignored) { /* Saved data still lists the incomplete copy. */ }
            throw new IllegalStateException("Could not copy the data. The server's own data is unchanged. "+e.getMessage(),e);
        }
    }

    /** Replaces a server's data. Unless declined, the current data is copied first, and a failed copy changes nothing. */
    private void replace(ObjectNode row,String volume,String image,boolean keep,String restored,Runnable work) {
        String name="auto-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")),target=snapshotVolume(row,name);
        if(keep && exists(target)) throw new IllegalStateException("An automatic snapshot is still being made. Try again.");
        whileStopped(row,()->{
            if(keep) copy(row,volume,target,name,image,true);
            work.run();
        });
        if(keep) prune(row,restored);
    }

    // Only removes copies that PortKit made itself. Named snapshots stay until the user deletes them.
    private void prune(ObjectNode row,String restored) {
        try {
            String prefix=snapshotVolume(row,"auto-");
            var old=docker.call("volume","ls","-q","--filter","label="+AUTO+"=true").lines()
                .filter(name->name.startsWith(prefix)).sorted(Comparator.reverseOrder()).skip(KEEP).toList();
            for(String name:old) {
                var info=inspect(name);
                if(!name.equals(restored) && isSnapshot(name,info) && "true".equals(info.path("Labels").path(AUTO).asText())
                    && ServiceCatalog.volumePart(row).equals(info.path("Labels").path("io.portkit.snapshot-service").asText()))
                    docker.call("volume","rm",name);
            }
        } catch(RuntimeException ignored) { /* The data is already replaced. Old copies stay in Saved data. */ }
    }

    public synchronized ArrayNode restore(String id,String name,String typedPort,boolean keep) {
        var row=confirmed(id,typedPort);
        String source=snapshotVolume(row,name);
        if(!exists(source)) throw new IllegalArgumentException("No snapshot named "+name+" exists for this server.");
        var labels=snapshotLabels(source);
        String current=image(id);
        requireSame(row,"snapshot",labels.path("io.portkit.snapshot-service").asText(),labels.path("io.portkit.snapshot-image").asText(),current);
        String volume=servers.verifiedVolume(row);
        docker.ensureImage(COPY_IMAGE);
        if(keep) checkSpace(source,volume); else checkSpace(source);
        replace(row,volume,current,keep,source,()->helper(RESTORE,source+":/from:ro",volume+":/to"));
        return inventory();
    }

    private static void requireSame(ObjectNode row,String what,String part,String saved,String current) {
        if(!ServiceCatalog.volumePart(row).equals(part))
            throw new IllegalStateException("This "+what+" belongs to another service or version ("+printable(part)+"). Nothing was changed.");
        if(!saved.equals(current) && (major(saved).isEmpty() || !major(saved).equals(major(current))))
            throw new IllegalStateException("This "+what+" was made with "+printable(saved)+" and the server runs "+current+". Nothing was changed.");
    }

    // These values can come from a file that somebody else made.
    private static String printable(String text) {
        String clean=text.replaceAll("[^A-Za-z0-9._:/@-]","");
        return clean.isEmpty()?"an unknown image":clean.substring(0,Math.min(clean.length(),120));
    }

    private String architecture() { return docker.call("version","--format","{{.Server.Arch}}").strip(); }

    /** Writes a server's data to a file that works on another computer. Returns the suggested file name. */
    synchronized String export(String id,Path target) {
        var row=server(id);
        String part=ServiceCatalog.volumePart(row),volume=servers.verifiedVolume(row);
        String meta=json.createObjectNode().put("format",1).put("service",part).put("image",image(id))
            .put("arch",architecture()).put("created",java.time.Instant.now().toString()).toString();
        docker.ensureImage(COPY_IMAGE);
        whileStopped(row,()->{
            if(!docker.drain(target,"run","--rm","--pull","never","--network","none","-v",volume+":/export/data:ro",COPY_IMAGE,"sh","-c",EXPORT,"sh",meta))
                throw new IllegalStateException("Could not copy the data to a file. The server's own data is unchanged.");
        });
        // A file that cannot be imported again is worse than an error now.
        try { DataArchive.inspect(target,json); }
        catch(IllegalArgumentException e) { throw new IllegalStateException("The exported file is not complete. Try again. The server's own data is unchanged.",e); }
        return part+"-"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))+".portkit.tar.gz";
    }

    /** Replaces a server's data with an exported file. The whole file is checked before the server stops. */
    synchronized ArrayNode load(String id,Path file,String typedPort,boolean keep) {
        var row=confirmed(id,typedPort);
        var info=DataArchive.inspect(file,json);
        String current=image(id),arch=info.meta().path("arch").asText();
        requireSame(row,"file",info.meta().path("service").asText(),info.meta().path("image").asText(),current);
        if(NATIVE.contains(row.path("service").asText()) && !arch.equals(architecture()))
            throw new IllegalStateException("This file comes from a computer with another processor type ("+printable(arch)
                +"). These database files are not portable between processors. Use the database's own dump tool, and load a .sql file with seed. Nothing was changed.");
        String volume=servers.verifiedVolume(row);
        docker.ensureImage(COPY_IMAGE);
        checkSpace(info.bytes(),keep,volume);
        replace(row,volume,current,keep,"",()->{
            try(var input=Files.newInputStream(file)) {
                if(docker.feed("data file",input,"run","--rm","-i","--pull","never","--network","none","-v",volume+":/to",COPY_IMAGE,"sh","-c",IMPORT).exit()!=0)
                    throw new IllegalStateException("Could not unpack the data file."+(keep?" The previous data is in an automatic snapshot.":""));
            } catch(IOException e) { throw new IllegalStateException("Could not read the data file. The server's own data is unchanged.",e); }
        });
        return inventory();
    }

    public synchronized ArrayNode reset(String id,String typedPort,boolean keep) {
        var row=confirmed(id,typedPort);
        String volume=servers.verifiedVolume(row);
        docker.ensureImage(COPY_IMAGE);
        if(keep) checkSpace(volume);
        replace(row,volume,keep?image(id):"",keep,"",()->helper(RESET,volume+":/to"));
        return inventory();
    }

    private static String major(String image) {
        int tag=image.lastIndexOf(':');
        if(image.contains("@") || tag<=image.lastIndexOf('/')) return "";
        var number=Pattern.compile("[0-9]+").matcher(image.substring(tag+1));
        return number.find()?image.substring(0,tag)+":"+number.group():"";
    }

    private JsonNode inspect(String volume) {
        try { return json.readTree(docker.call("volume","inspect",volume)).path(0); }
        catch(IOException e) { throw new IllegalStateException("Cannot inspect the saved data. Nothing was changed.",e); }
    }

    private boolean unused(String volume) {
        return docker.call("ps","-aq","--no-trunc","--filter","volume="+volume).isBlank();
    }

    private static boolean isSnapshot(String name,JsonNode info) {
        return VOLUME.matcher(name).matches() && name.equals(info.path("Name").asText())
            && "true".equals(info.path("Labels").path(LABEL).asText())
            && info.path("Labels").path("io.portkit.snapshot-service").asText().matches(PART);
    }

    private static boolean isSaved(String name,JsonNode info) {
        var labels=info.path("Labels");
        String project=labels.path("com.docker.compose.project").asText(),part=labels.path("com.docker.compose.volume").asText();
        return name.equals(info.path("Name").asText()) && "true".equals(labels.path("io.portkit.managed").asText())
            && project.matches("portkit-[0-9a-f]{12}") && name.equals(project+"_"+part)
            && (ServiceCatalog.isDataVolume(part) || "true".equals(labels.path("io.portkit.custom-volume").asText()));
    }

    private JsonNode snapshotLabels(String volume) {
        var info=inspect(volume);
        if(!isSnapshot(volume,info)) throw new IllegalStateException("Cannot verify this snapshot. Nothing was changed.");
        return info.path("Labels");
    }

    /** Permanently deletes one snapshot, or data that no container uses any more. */
    public synchronized ArrayNode delete(String volume,String typedName) {
        if(volume==null || !volume.matches("portkit-[A-Za-z0-9._-]{1,110}")) throw new IllegalArgumentException("Unknown saved data.");
        var info=inspect(volume);
        boolean snapshot=isSnapshot(volume,info);
        if(!snapshot && !isSaved(volume,info)) throw new IllegalStateException("Cannot verify this data. Nothing was deleted.");
        String expected=info.path("Labels").path(snapshot?"io.portkit.snapshot-name":"com.docker.compose.volume").asText();
        if(!expected.equals(typedName)) throw new IllegalArgumentException("Type "+expected+" to confirm permanent deletion.");
        if(!unused(volume)) throw new IllegalStateException("A container still uses this data. Drop that server first.");
        docker.call("volume","rm",volume);
        if(!snapshot) releaseFolder(info.path("Labels"));
        return inventory();
    }

    // Frees the port that a dashboard folder reserved for the data that is now gone.
    private void releaseFolder(JsonNode labels) {
        String dir=paths.path(labels.path("com.docker.compose.project").asText()),part=labels.path("com.docker.compose.volume").asText();
        if(dir.isEmpty()) return;
        String folder=Path.of(dir).getFileName().toString(),port=folder.substring(folder.lastIndexOf('-')+1);
        for(var type:ServiceCatalog.SERVICES) {
            if(part.equals(type.id())) ProjectFolders.cleanup(projectsRoot,Path.of(dir),json,type.id(),port);
            else if(ServiceCatalog.volumeParts(type.id()).contains(part))
                ProjectFolders.cleanup(projectsRoot,Path.of(dir),json,type.id()+"@"+part.substring(type.id().length()+1),port);
        }
    }

    public synchronized ArrayNode recreate(String volume) {
        var info=inspect(volume);
        if(!isSaved(volume,info) || !unused(volume)) throw new IllegalStateException("This data already has a server or cannot be verified.");
        String dir=paths.path(info.path("Labels").path("com.docker.compose.project").asText());
        if(dir.isEmpty()) throw new IllegalStateException("PortKit does not know the project folder for this data. Run portkit up in that folder.");
        projects.recreate(dir);
        return inventory();
    }

    /** Snapshots and detached data volumes, with sizes and creation dates. */
    public ArrayNode inventory() {
        var result=json.createArrayNode();
        Map<String,Double> sizes=Map.of();
        try { sizes=metrics.storage(Set.of()).volumes(); }
        catch(IOException|IllegalStateException ignored) { /* Sizes are optional. */ }
        var names=new LinkedHashSet<String>();
        for(String label:List.of(LABEL,"io.portkit.managed"))
            names.addAll(docker.call("volume","ls","-q","--filter","label="+label+"=true").lines().toList());
        for(String name:names) {
            var info=inspect(name);
            var labels=info.path("Labels");
            boolean snapshot=isSnapshot(name,info);
            // Volumes with a server, running or stopped, already have a dashboard row.
            if(!snapshot && (!isSaved(name,info) || !unused(name))) continue;
            var item=result.addObject().put("name",name).put("kind",snapshot?"snapshot":"saved")
                .put("created",info.path("CreatedAt").asText(""));
            if(sizes.containsKey(name)) item.put("size",sizes.get(name));
            if(snapshot) item.put("service",labels.path("io.portkit.snapshot-service").asText())
                .put("label",labels.path("io.portkit.snapshot-name").asText())
                .put("project","portkit-"+name.substring("portkit-snap-".length(),"portkit-snap-".length()+12))
                .put("image",labels.path("io.portkit.snapshot-image").asText())
                .put("port",labels.path("io.portkit.snapshot-port").asText())
                .put("auto","true".equals(labels.path(AUTO).asText()));
            else {
                String project=labels.path("com.docker.compose.project").asText(),dir=paths.path(project);
                item.put("service",labels.path("com.docker.compose.volume").asText())
                    .put("label",labels.path("com.docker.compose.volume").asText()).put("project",project).put("dir",dir)
                    .put("recreate",!dir.isEmpty() && Files.isRegularFile(Path.of(dir).resolve("portkit.json"),LinkOption.NOFOLLOW_LINKS));
            }
        }
        return result;
    }

    /** The snapshot names of one server, for the CLI. */
    public String names(String id) {
        var row=server(id);
        String project=DockerClient.project(row.get("dir").asText()),part=ServiceCatalog.volumePart(row);
        var text=new StringBuilder();
        for(var item:inventory()) if("snapshot".equals(item.path("kind").asText()) && project.equals(item.path("project").asText())
            && part.equals(item.path("service").asText()))
            text.append(item.path("label").asText()).append("  ").append(item.path("created").asText()).append('\n');
        return text.isEmpty()?"No snapshots for this server.":text.toString().stripTrailing();
    }
}
