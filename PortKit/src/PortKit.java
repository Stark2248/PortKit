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
        var request=HttpRequest.newBuilder(URI.create(ORIGIN+"/api/"+path))
            .timeout(Duration.ofMinutes(path.equals("project/up") ? 165 : 8))
            .header("Content-Type",type)
            .header("Origin",ORIGIN).header("X-PortKit","monitor")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            var response=client.send(request,HttpResponse.BodyHandlers.ofString(UTF_8));
            if(response.statusCode()!=200) throw new IllegalStateException(response.body());
            return response;
        } catch(IOException ex) {
            throw new IllegalStateException("Cannot reach PortKit Monitor at "+ORIGIN+". Start the Spring Boot backend and retry.",ex);
        }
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
                portkit search NAME [--official]
                portkit up [postgres:5433 kafka redis]
                Omit a port to pick an available one for a new project. Use service:port to pin it.
                SQL Server Developer requires --accept-sqlserver-eula after reviewing https://aka.ms/useterms
                portkit start SERVICE | stop SERVICE
                portkit drop SERVICE  (interactive, keeps data by default)
                portkit status | logs | config | down
                portkit kit [SERVICE] [--framework spring-boot|spring-boot-yml|django|express|env] [--save]
                Add --project DIR to any command. Requires PortKit Monitor on 127.0.0.1:4781.""");
            return;
        }
        String action=args.removeFirst();
        if(action.equals("search")) {
            boolean official=args.remove("--official");
            if(args.size()!=1) throw new IllegalArgumentException("Use portkit search NAME [--official]");
            System.out.println(send("images/search/text","application/x-www-form-urlencoded; charset=UTF-8",
                param("query",args.getFirst())+"&officialOnly="+official).body());
            return;
        }
        if(!Set.of("up","start","stop","drop","status","logs","config","down","kit").contains(action))
            throw new IllegalArgumentException("Unknown command. Run portkit --help.");
        Path dir=Path.of(option(args,"--project",".")).toRealPath();
        if(!Files.isDirectory(dir)) throw new IOException("Choose a project directory.");
        Path file=dir.resolve("portkit.json");
        var fields=new ArrayList<String>();
        if(action.equals("up") && args.remove("--accept-sqlserver-eula")) fields.add(param("acceptSqlServerEula","true"));
        String manifest=Files.exists(file)?Files.readString(file):null;
        if(action.equals("up") && !args.isEmpty()) {
            var specs=new ArrayList<String>();
            for(String arg:args) specs.add(param("spec",arg));
            if(manifest!=null) specs.add(param("manifest",manifest));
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
                    var cmd=new ArrayList<>(List.of(Path.of(System.getProperty("java.home"),"bin",
                        System.getProperty("os.name").startsWith("Windows")?"java.exe":"java").toString(),
                        "-Dportkit.version="+slot.split("-")[0],"-jar",root.resolve(slot).resolve("portkit.jar").toString()));
                    cmd.addAll(List.of(args));
                    System.exit(new ProcessBuilder(cmd).inheritIO().start().waitFor());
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
