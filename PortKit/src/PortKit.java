import java.io.IOException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class PortKit {
    private static final String ORIGIN="http://127.0.0.1:4781";
    private final HttpClient client=HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
        .connectTimeout(Duration.ofSeconds(4)).version(HttpClient.Version.HTTP_1_1).build();

    private static String param(String name,String value) {
        return name+"="+URLEncoder.encode(value,UTF_8);
    }

    private HttpResponse<String> post(String action,List<String> fields) throws InterruptedException {
        return send("project/"+action,"application/x-www-form-urlencoded; charset=UTF-8",String.join("&",fields));
    }

    private HttpResponse<String> send(String path,String type,String body) throws InterruptedException {
        return send(path,type,HttpRequest.BodyPublishers.ofString(body),path.equals("project/up") ? 165 : 8);
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(ORIGIN+"/api/"+path)).header("Origin",ORIGIN).header("X-PortKit","monitor");
    }

    private HttpResponse<String> send(String path,String type,HttpRequest.BodyPublisher body,int minutes) throws InterruptedException {
        return exchange(request(path).timeout(Duration.ofMinutes(minutes)).header("Content-Type",type).POST(body).build());
    }

    private String get(String path) throws InterruptedException {
        return exchange(request(path).timeout(Duration.ofMinutes(3)).GET().build()).body();
    }

    private HttpResponse<String> exchange(HttpRequest request) throws InterruptedException {
        try {
            var response=client.send(request,HttpResponse.BodyHandlers.ofString(UTF_8));
            if(response.statusCode()!=200) throw new IllegalStateException(message(response.body()));
            return response;
        } catch(ConnectException|HttpConnectTimeoutException ex) {
            throw new IllegalStateException("Cannot reach PortKit Monitor at "+ORIGIN+". Start the monitor and retry, or run portkit doctor.",ex);
        } catch(IOException ex) {
            throw new IllegalStateException("PortKit Monitor closed the connection. Check the dashboard before you retry.",ex);
        }
    }

    // JSON endpoints wrap their message. Text endpoints send it as it is.
    static String message(String body) {
        var match=java.util.regex.Pattern.compile("^\\{\"error\":\"((?:[^\"\\\\]|\\\\.)*)\"\\}$").matcher(body.strip());
        return match.matches()?match.group(1).replace("\\n","\n").replace("\\\"","\"").replace("\\\\","\\"):body;
    }

    static String quote(String value) {
        var text=new StringBuilder("\"");
        for(char c:value.toCharArray()) {
            if(c=='"' || c=='\\') text.append('\\').append(c);
            else if(c<32) text.append(String.format("\\u%04x",(int)c));
            else text.append(c);
        }
        return text.append('"').toString();
    }

    private boolean monitorReady() throws InterruptedException {
        try { return get("monitor/status").equals("portkit-monitor"); }
        catch(IllegalStateException e) { return false; }
    }

    /** Installed copies keep the monitor next to the private Java runtime that runs this CLI. */
    static Path installation(Path javaHome) {
        Path dir=javaHome.toAbsolutePath().normalize();
        for(int i=0;i<5 && dir!=null;i++,dir=dir.getParent())
            if(Files.isRegularFile(dir.resolve("target/monitor-1.0.jar"))) return dir;
        return null;
    }

    // An installed base from an earlier release starts this updated CLI from Data/releases/BASE/SLOT without naming Data.
    private static String dataFolder() {
        try {
            Path slot=Path.of(PortKit.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
            Path releases=slot.getParent().getParent();
            return releases.getFileName().toString().equals("releases")?releases.getParent().toString():null;
        } catch(URISyntaxException|RuntimeException e) { return null; }
    }

    private void ensureMonitor() throws IOException,InterruptedException {
        if(monitorReady()) return;
        Path app=installation(Path.of(System.getProperty("java.home")));
        String data=System.getProperty("portkit.data.dir",System.getProperty("portkit.data"));
        if(data==null) data=dataFolder();
        if(app==null || data==null) return;
        System.err.println("Starting PortKit Monitor...");
        var command=new ArrayList<>(List.of(java(),"-Dportkit.data="+Path.of(data).toAbsolutePath().normalize(),
            "-jar",app.resolve("target/monitor-1.0.jar").toString(),"--launch","--no-browser"));
        // Like monitor.sh: survive a closed terminal and find Docker in its usual folders.
        if(!System.getProperty("os.name").startsWith("Windows")) command.addAll(0,List.of("sh","-c",
            "trap '' HUP; PATH=\"$PATH:/opt/homebrew/bin:/usr/local/bin:$HOME/.docker/bin:/Applications/Docker.app/Contents/Resources/bin\"; export PATH; exec \"$@\"","sh"));
        var process=new ProcessBuilder(command).directory(app.toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        if(process.waitFor()!=0 || !monitorReady())
            throw new IllegalStateException("PortKit Monitor did not start. Run portkit doctor for details.");
    }

    private static String java() {
        return Path.of(System.getProperty("java.home"),"bin",
            System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString();
    }

    private record Check(String name,boolean ok,String detail) {}

    /** Returns the command's output, or null when it is missing, fails or hangs. */
    private static String probe(String... command) throws InterruptedException {
        Process process=null;
        try {
            process=new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            process.getOutputStream().close();
            if(!process.waitFor(15,java.util.concurrent.TimeUnit.SECONDS) || process.exitValue()!=0) return null;
            return new String(process.getInputStream().readAllBytes(),UTF_8).strip();
        } catch(IOException e) { return null; }
        finally { if(process!=null && process.isAlive()) process.destroyForcibly(); }
    }

    private boolean doctor(boolean json) throws InterruptedException {
        var checks=new ArrayList<Check>();
        String client=probe("docker","--version"),engine=client==null?null:probe("docker","version","--format","{{.Server.Version}} {{.Server.Os}}/{{.Server.Arch}}");
        String compose=client==null?null:probe("docker","compose","version","--short");
        checks.add(new Check("Docker CLI",client!=null,client!=null?client:"Not found. Install Docker and open a new terminal."));
        checks.add(new Check("Docker engine",engine!=null,engine!=null?engine:"Not reachable. Start Docker and check docker info."));
        if(engine!=null) checks.add(new Check("Linux containers",engine.contains(" linux/"),engine.contains(" linux/")?"Yes":"Switch Docker to Linux containers."));
        boolean v2=compose!=null && compose.replaceFirst("^v","").matches("([2-9]|[1-9][0-9]+)[.].*");
        checks.add(new Check("Docker Compose",v2,v2?compose:"Install Docker Compose v2."));
        boolean ready=monitorReady(),free=false;
        if(!ready) try(var socket=new ServerSocket()) {
            socket.bind(new InetSocketAddress("127.0.0.1",4781));
            free=true;
        } catch(IOException ignored) { /* Another program holds the port. */ }
        String version="";
        if(ready) try { version=get("updates/version"); } catch(IllegalStateException ignored) { /* Older monitor. */ }
        checks.add(new Check("PortKit Monitor",ready,ready?"Running on 127.0.0.1:4781":
            free?"Not running. Start PortKit Monitor.":"Port 4781 is used by another program."));
        String own=System.getProperty("portkit.version","1.2.2");
        checks.add(new Check("Version",version.isEmpty() || version.equals(own),"CLI "+own+(version.isEmpty()?"":", monitor "+version)));
        try {
            // Docker Desktop has its own disk. Snapshots check that one before copying.
            long gib=Files.getFileStore(Path.of(System.getProperty("user.home"))).getUsableSpace()>>30;
            checks.add(new Check("Disk space",gib>=5,gib+" GiB free on this computer"+(gib>=5?"":". Images need several GiB.")));
        } catch(IOException e) { checks.add(new Check("Disk space",false,"Cannot read free space.")); }
        boolean ok=checks.stream().allMatch(Check::ok);
        if(json) System.out.println("{\"ok\":"+ok+",\"checks\":["+String.join(",",checks.stream()
            .map(c->"{\"name\":"+quote(c.name)+",\"ok\":"+c.ok+",\"detail\":"+quote(c.detail)+"}").toList())+"]}");
        else for(var c:checks) System.out.printf("%-5s %-17s %s%n",c.ok?"ok":"FAIL",c.name,c.detail);
        return ok;
    }

    private String serverId(List<String> fields) throws InterruptedException {
        String id=post("drop-preview",fields).headers().firstValue("X-PortKit-Id").orElse("");
        if(!id.matches("[0-9a-f]{64}")) throw new IllegalStateException("Cannot verify the selected server.");
        return id;
    }

    private void logs(String id,boolean follow) throws IOException,InterruptedException {
        var request=request("servers/"+id+"/logs/text?follow="+follow).POST(HttpRequest.BodyPublishers.noBody()).build();
        var response=client.send(request,HttpResponse.BodyHandlers.ofInputStream());
        try(var reader=new BufferedReader(new InputStreamReader(response.body(),UTF_8))) {
            if(response.statusCode()!=200) throw new IllegalStateException(reader.readLine());
            // NUL bytes only tell the monitor that this terminal is still open.
            for(String line;(line=reader.readLine())!=null;) {
                line=line.replace("\0","");
                if(!line.isEmpty()) System.out.println(line);
            }
        }
    }

    /** The three plain fields of an export reply: a token, a file name and a size. */
    static String field(String json,String name) {
        var match=java.util.regex.Pattern.compile("\""+name+"\":\"?([A-Za-z0-9._-]+)").matcher(json);
        if(!match.find()) throw new IllegalStateException("PortKit Monitor sent an unexpected reply.");
        return match.group(1);
    }

    private void exportData(String service,String requested,List<String> fields) throws IOException,InterruptedException {
        if(!requested.isEmpty() && Files.exists(Path.of(requested))) throw new IOException(requested+" already exists. Choose another file name.");
        String id=serverId(fields);
        System.err.println("Copying the data. "+service+" is stopped until this is done...");
        String reply=send("servers/"+id+"/export","application/json",HttpRequest.BodyPublishers.ofString("{}"),130).body();
        Path target=(requested.isEmpty()?Path.of(field(reply,"file")):Path.of(requested)).toAbsolutePath();
        // Written next to the target first, so an interrupted copy never looks like a finished export.
        Path part=Files.createTempFile(target.getParent(),".portkit-",".part");
        try {
            var response=client.send(request("exports/"+field(reply,"token")).GET().build(),HttpResponse.BodyHandlers.ofFile(part));
            if(response.statusCode()!=200 || Files.size(part)!=Long.parseLong(field(reply,"size")))
                throw new IOException("The data file did not arrive completely. Try again.");
            Files.move(part,target);
        } finally { Files.deleteIfExists(part); }
        System.out.println("Saved the data of "+service+" to "+target+". It holds everything in the database, so keep it private.");
    }

    /** Reads NAME=value lines of the environment kit. Comments and blank lines are skipped. */
    static Map<String,String> environment(String kit) {
        var result=new LinkedHashMap<String,String>();
        for(String line:kit.lines().toList()) {
            int at=line.indexOf('=');
            if(at>0 && line.substring(0,at).matches("[A-Za-z_][A-Za-z0-9_]*")) result.put(line.substring(0,at),line.substring(at+1));
        }
        return result;
    }

    /** Windows starts only .exe files by bare name, so npm needs its full path to npm.cmd. */
    static String resolve(String command,String path,String extensions) {
        if(path==null || command.contains("/") || command.contains("\\") || command.matches(".*[.][A-Za-z]{2,4}$")) return command;
        for(String folder:path.split(";")) for(String extension:extensions.split(";")) {
            if(folder.isBlank() || extension.isBlank()) continue;
            var file=Path.of(folder.replace("\"",""),command+extension.toLowerCase(Locale.ROOT));
            if(Files.isRegularFile(file)) return file.toString();
        }
        return command;
    }

    private static int launch(List<String> command,Map<String,String> settings) throws InterruptedException {
        var builder=new ProcessBuilder(command);
        if(System.getProperty("os.name").startsWith("Windows"))
            command.set(0,resolve(command.getFirst(),System.getenv("PATH"),Objects.requireNonNullElse(System.getenv("PATHEXT"),".COM;.EXE;.BAT;.CMD")));
        builder.environment().putAll(settings);
        System.err.println("Set "+String.join(", ",settings.keySet()));
        try { return attached(builder); }
        catch(IOException e) {
            System.err.println("Cannot run "+command.getFirst()+". Check that it is installed and on your PATH.");
            return 127;
        }
    }

    /** Runs a program in this terminal. After Ctrl+C it gets time to shut down before the prompt returns. */
    private static int attached(ProcessBuilder builder) throws IOException,InterruptedException {
        var process=builder.inheritIO().start();
        var hook=new Thread(()->{
            try {
                if(process.waitFor(5,java.util.concurrent.TimeUnit.SECONDS)) return;
                process.descendants().forEach(ProcessHandle::destroy);
                process.destroy();
                process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS);
            } catch(InterruptedException ignored) { /* The terminal is closing. */ }
        });
        Runtime.getRuntime().addShutdownHook(hook);
        int code=process.waitFor();
        try { Runtime.getRuntime().removeShutdownHook(hook); }
        catch(IllegalStateException ignored) { /* Already shutting down. */ }
        return code;
    }

    static boolean confirmReplace(BufferedReader input,String action,String port) throws IOException {
        return port.equals(ask(input,action+" Type "+port+" to confirm:"));
    }

    private void data(String action,Path dir,String service,String name,List<String> fields,boolean keep) throws IOException,InterruptedException {
        var preview=post("drop-preview",fields);
        String id=preview.headers().firstValue("X-PortKit-Id").orElse(""),port=preview.headers().firstValue("X-PortKit-Port").orElse("");
        if(!id.matches("[0-9a-f]{64}") || !port.matches("[0-9]{1,5}")) throw new IllegalStateException("Cannot verify the selected server.");
        String type="application/json",path="servers/"+id+"/";
        if(action.equals("snapshots")) {
            System.out.println(get(path+"snapshots/text"));
            return;
        }
        if(action.equals("snapshot")) {
            send(path+"snapshots",type,HttpRequest.BodyPublishers.ofString("{\"name\":"+quote(name)+"}"),30);
            System.out.println("Saved a snapshot of "+service+". List it with portkit snapshots "+service+".");
            return;
        }
        boolean restore=action.equals("restore"),load=action.equals("import-data");
        if(load && !Files.isRegularFile(Path.of(name))) throw new IOException("Cannot find the data file "+name+".");
        System.out.printf("Project  %s%nServer   %s on 127.0.0.1:%s (%s)%n",dir,service,port,preview.body());
        var input=new BufferedReader(new InputStreamReader(System.in,UTF_8));
        if(!confirmReplace(input,(load?"Replace all current data with "+name+"?":restore?"Replace all current data with snapshot "+name+"?":"Delete all current data and start empty?")
            +(keep?" PortKit keeps an automatic snapshot of it first.":" This cannot be undone."),port)) {
            System.out.println("Cancelled. Nothing was changed.");
            return;
        }
        if(load) send(path+"import?confirmed=true&typedPort="+port+"&keepCurrent="+keep,"application/octet-stream",
            HttpRequest.BodyPublishers.ofFile(Path.of(name)),130);
        else send(path+action,type,HttpRequest.BodyPublishers.ofString("{\"confirmed\":true,\"typedPort\":"+quote(port)
            +",\"keepCurrent\":"+keep+(restore?",\"snapshot\":"+quote(name):"")+"}"),60);
        System.out.println(load?"Loaded "+name+" into "+service+".":restore?"Restored "+service+" from "+name+".":"Reset "+service+". It starts with an empty data volume.");
        if(keep) System.out.println("The previous data is in an automatic snapshot. List it with portkit snapshots "+service+".");
    }

    private static String ask(BufferedReader input,String prompt) throws IOException {
        System.out.print(prompt+" ");
        System.out.flush();
        String line=input.readLine();
        return line==null?null:line.strip();
    }

    static Optional<Boolean> confirmDrop(BufferedReader input,String port) throws IOException {
        String answer=ask(input,"Also permanently delete this server's data? [y/N]");
        if(answer==null) return Optional.empty();
        boolean erase=answer.equalsIgnoreCase("y") || answer.equalsIgnoreCase("yes");
        if(!erase && !answer.isEmpty() && !answer.equalsIgnoreCase("n") && !answer.equalsIgnoreCase("no"))
            return Optional.empty();
        if(erase && !port.equals(ask(input,"This cannot be undone. Type "+port+" to confirm data deletion:")))
            return Optional.empty();
        String finalAnswer=ask(input,erase?"Drop this server AND delete its data? [y/N]":
            "Drop this server and keep its data? [y/N]");
        if(!"yes".equalsIgnoreCase(finalAnswer) && !"y".equalsIgnoreCase(finalAnswer)) return Optional.empty();
        return Optional.of(erase);
    }

    private void drop(Path dir,String service,List<String> fields) throws IOException,InterruptedException {
        var preview=post("drop-preview",fields);
        String id=preview.headers().firstValue("X-PortKit-Id").orElse("");
        String port=preview.headers().firstValue("X-PortKit-Port").orElse("");
        if(!id.matches("[0-9a-f]{64}") || !port.matches("[0-9]{1,5}"))
            throw new IllegalStateException("Cannot verify the selected server.");
        System.out.printf("Project  %s%nServer   %s on 127.0.0.1:%s (%s)%n",dir,service,port,preview.body());
        System.out.println("Removing this container disconnects its clients. The project manifest will stay unchanged.");
        var choice=confirmDrop(new BufferedReader(new InputStreamReader(System.in,UTF_8)),port);
        if(choice.isEmpty()) {
            System.out.println("Cancelled. Nothing was removed.");
            return;
        }
        boolean erase=choice.get();
        String payload="""
            {"confirmed":true,"port":"%s","deleteData":%s,"typedPort":"%s"}
            """.formatted(port,erase,erase?port:"");
        send("servers/"+id+"/drop","application/json",payload);
        System.out.printf("Dropped %s on port %s. %s%n",service,port,erase?"Data deleted.":"Data kept in Docker.");
    }

    static String option(List<String> args,String flag,String fallback) {
        int index=args.indexOf(flag);
        if(index<0) return fallback;
        args.remove(index);
        if(index==args.size() || args.get(index).startsWith("--") || args.get(index).isBlank())
            throw new IllegalArgumentException("Missing value for "+flag);
        return args.remove(index);
    }

    static void save(Path dir,String name,String text) throws IOException {
        if(!name.matches("[a-zA-Z0-9._-]+") || name.equals(".") || name.equals(".."))
            throw new IllegalArgumentException("Invalid export name.");
        Path dest=dir.resolve(name);
        var attrs=Files.getFileStore(dir).supportsFileAttributeView("posix")
            ? new java.nio.file.attribute.FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))}
            : new java.nio.file.attribute.FileAttribute<?>[0];
        try(var out=Files.newByteChannel(dest,Set.of(StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE),attrs)) {
            var bytes=UTF_8.encode(text+"\n");
            while(bytes.hasRemaining()) out.write(bytes);
        } catch(FileAlreadyExistsException e) {
            throw new IOException(dest+" already exists. Move it before saving a new kit.");
        }
        System.out.println("Saved "+dest+". Keep it out of version control.");
    }

    void run(List<String> args) throws IOException,InterruptedException {
        if(args.isEmpty() || args.getFirst().equals("--help")) {
            System.out.println("""
                portkit version
                portkit doctor [--json]          Check Docker, Compose, the monitor and disk space
                portkit list [--json]            Show the servers of every project
                portkit search NAME [--official]
                portkit up [postgres:5433 kafka redis]
                Omit a port to pick an available one for a new project. Use service:port to pin it.
                Choose a version with postgres@17, mysql@8.0 or mongodb@7.0.
                Add custom with --custom FILE, or --scrape 127.0.0.1:PORT for Prometheus.
                SQL Server Developer requires --accept-sqlserver-eula after reviewing https://aka.ms/useterms
                portkit start SERVICE | stop SERVICE
                portkit drop SERVICE  (interactive, keeps data by default)
                portkit status [--json] | config | down
                portkit logs [SERVICE [-f]]
                portkit snapshot SERVICE [NAME] | snapshots SERVICE
                portkit restore SERVICE NAME | reset SERVICE  (interactive, replaces data)
                Both keep the current data as an automatic snapshot. Add --no-snapshot to skip it.
                portkit seed SERVICE FILE
                portkit export-data SERVICE [FILE]    Save all data to a file for another computer
                portkit import-data SERVICE FILE      (interactive, replaces data)
                portkit run [SERVICES] -- COMMAND
                Starts the project's services and runs COMMAND with their connection settings.
                portkit kit [SERVICE] [--framework NAME] [--save]
                Frameworks: spring-boot, spring-boot-yml, django, express, env, sqlalchemy, prisma, go, dotnet
                portkit export [--save]          Write a Compose file that works without PortKit
                Add --project DIR to any project command. Requires PortKit Monitor on 127.0.0.1:4781.""");
            return;
        }
        String action=args.removeFirst();
        List<String> command=null;
        if(action.equals("run")) {
            int split=args.indexOf("--");
            if(split<0 || split==args.size()-1) throw new IllegalArgumentException("Use portkit run [SERVICES] -- COMMAND, for example portkit run -- npm start");
            command=new ArrayList<>(args.subList(split+1,args.size()));
            args.subList(split,args.size()).clear();
            action="up";
        }
        if(action.equals("doctor")) {
            boolean json=args.remove("--json");
            if(!args.isEmpty()) throw new IllegalArgumentException("Use portkit doctor [--json]");
            if(!doctor(json)) System.exit(1);
            return;
        }
        if(action.equals("list")) {
            boolean json=args.remove("--json");
            if(!args.isEmpty()) throw new IllegalArgumentException("Use portkit list [--json]");
            ensureMonitor();
            System.out.println(json?send("refresh","application/json","{}").body():get("servers/text"));
            return;
        }
        if(action.equals("search")) {
            boolean official=args.remove("--official");
            if(args.size()!=1) throw new IllegalArgumentException("Use portkit search NAME [--official]");
            ensureMonitor();
            System.out.println(send("images/search/text","application/x-www-form-urlencoded; charset=UTF-8",
                param("query",args.getFirst())+"&officialOnly="+official).body());
            return;
        }
        if(!Set.of("up","start","stop","drop","status","logs","config","down","kit","export",
            "snapshot","snapshots","restore","reset","seed","export-data","import-data").contains(action))
            throw new IllegalArgumentException("Unknown command. Run portkit --help.");
        Path dir=Path.of(option(args,"--project",".")).toRealPath();
        if(!Files.isDirectory(dir)) throw new IOException("Choose a project directory.");
        Path file=dir.resolve("portkit.json");
        var fields=new ArrayList<String>();
        if(action.equals("up") && args.remove("--accept-sqlserver-eula")) fields.add(param("acceptSqlServerEula","true"));
        String custom=option(args,"--custom",null),scrape=option(args,"--scrape",null);
        if((custom!=null || scrape!=null) && !action.equals("up")) throw new IllegalArgumentException("Use --custom and --scrape with portkit up.");
        String manifest=Files.exists(file)?Files.readString(file):null;
        if((custom!=null || scrape!=null) && (manifest!=null || args.isEmpty()))
            throw new IllegalArgumentException("Use --custom and --scrape with service names in a new project. Edit portkit.json to change them.");
        boolean keep=!args.remove("--no-snapshot");
        if(!keep && !Set.of("restore","reset","import-data").contains(action)) throw new IllegalArgumentException("Use --no-snapshot with restore, reset or import-data.");
        ensureMonitor();
        if(command!=null) System.err.println("Starting the services of "+dir+"...");
        if(action.equals("up") && !args.isEmpty()) {
            var specs=new ArrayList<String>();
            for(String arg:args) specs.add(param("spec",arg));
            if(manifest!=null) specs.add(param("manifest",manifest));
            if(custom!=null) specs.add(param("custom",Files.readString(Path.of(custom))));
            if(scrape!=null) specs.add(param("scrape",scrape));
            String validated=post("manifest",specs).body();
            if(manifest==null) Files.writeString(file,validated+"\n",StandardOpenOption.CREATE_NEW);
            manifest=validated;
            args.clear();
        }
        if(manifest==null) throw new IOException("No portkit.json in "+dir+". Run portkit up with service names first.");
        fields.add(param("manifest",manifest));
        fields.add(param("directory",dir.toString()));
        boolean save=false;
        if(action.equals("kit")) {
            save=args.remove("--save");
            fields.add(param("framework",option(args,"--framework","env")));
            if(!args.isEmpty()) fields.add(param("service",args.removeFirst()));
        } else if(action.equals("export")) save=args.remove("--save");
        else if(action.equals("status") && args.remove("--json")) {
            if(!args.isEmpty()) throw new IllegalArgumentException("Unexpected argument: "+args.getFirst());
            System.out.println(get("servers/project?"+param("dir",dir.toString())));
            return;
        } else if(action.equals("logs") && !args.isEmpty()) {
            boolean follow=args.remove("-f") | args.remove("--follow");
            if(args.size()!=1) throw new IllegalArgumentException("Use portkit logs SERVICE [-f]");
            fields.add(param("service",args.removeFirst()));
            logs(serverId(fields),follow);
            return;
        } else if(Set.of("snapshot","snapshots","restore","reset","seed","export-data","import-data").contains(action)) {
            int most=action.equals("snapshots") || action.equals("reset")?1:2,least=Set.of("restore","seed","import-data").contains(action)?2:1;
            if(args.size()<least || args.size()>most) throw new IllegalArgumentException("Run portkit --help to see how to use "+action+".");
            String service=args.removeFirst(),name=args.isEmpty()?"":args.removeFirst();
            fields.add(param("service",service));
            if(action.equals("export-data")) exportData(service,name,fields);
            else if(!action.equals("seed")) data(action,dir,service,name,fields,keep);
            else {
                Path script=Path.of(name);
                if(!Files.isRegularFile(script)) throw new IOException("Cannot find the seed file "+name+".");
                send("servers/"+serverId(fields)+"/seed","application/octet-stream",HttpRequest.BodyPublishers.ofFile(script),35);
                System.out.println("Loaded "+script.getFileName()+" into "+service+".");
            }
            return;
        } else if(action.equals("start") || action.equals("stop") || action.equals("drop")) {
            if(args.size()!=1) throw new IllegalArgumentException("Specify one configured service.");
            String service=args.removeFirst();
            fields.add(param("service",service));
            if(action.equals("drop")) {
                drop(dir,service,fields);
                return;
            }
        }
        if(!args.isEmpty()) throw new IllegalArgumentException("Unexpected argument: "+args.getFirst());
        var response=post(action,fields);
        if(command!=null) System.exit(launch(command,environment(response.body())));
        if(save) save(dir,response.headers().firstValue("X-PortKit-File").orElseThrow(),response.body());
        else if(!response.body().isBlank()) System.out.println(response.body());
    }

    public static void main(String[] args) {
        try {
            String data=System.getProperty("portkit.data");
            if(data!=null) {
                Path root=Path.of(data,"releases","1.2.2");
                Path active=root.resolve("current");
                if(Files.exists(active)) {
                    String slot=Files.readString(active).strip();
                    if(!slot.matches("[0-9]+[.][0-9]+[.][0-9]+-[0-9]+")) throw new IOException("Invalid update slot");
                    var cmd=new ArrayList<>(List.of(java(),"-Dportkit.data.dir="+data,
                        "-Dportkit.version="+slot.split("-")[0],"-jar",root.resolve(slot).resolve("portkit.jar").toString()));
                    cmd.addAll(List.of(args));
                    System.exit(attached(new ProcessBuilder(cmd)));
                }
            }
            if(args.length==1 && (args[0].equals("--version") || args[0].equals("version"))) {
                System.out.println("PortKit "+System.getProperty("portkit.version","1.2.2"));
                return;
            }
            new PortKit().run(new ArrayList<>(List.of(args)));
        }
        catch(Exception e) { System.err.println(e.getMessage()); System.exit(1); }
    }
}
