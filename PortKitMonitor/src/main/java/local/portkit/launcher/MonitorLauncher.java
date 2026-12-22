package local.portkit.launcher;

import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import local.portkit.platform.HostPlatform;

public final class MonitorLauncher {
    public static final String BASE="1.2.2";
    private static final URI HOME=URI.create("http://127.0.0.1:4781/");
    private static final HttpClient CLIENT=HttpClient.newBuilder()
        .proxy(HttpClient.Builder.NO_PROXY).connectTimeout(Duration.ofSeconds(1)).build();

    public static String version() { return System.getProperty("portkit.version",BASE); }
    public static Path releases(Path data) {
        // Older installed launchers predate the explicit base property.
        String base=Boolean.getBoolean("portkit.installed") ? System.getProperty("portkit.base","1.2.0") : BASE;
        return data.resolve("releases").resolve(base);
    }

    private static String get(String path) throws IOException,InterruptedException {
        var request=HttpRequest.newBuilder(HOME.resolve(path)).timeout(Duration.ofSeconds(2)).build();
        var response=CLIENT.send(request,HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()!=200) throw new IOException("Unexpected response from port 4781.");
        return response.body();
    }

    static boolean ready() throws IOException,InterruptedException {
        try {
            if(get("api/monitor/status").equals("portkit-monitor")) return true;
            throw new IOException("Port 4781 is occupied by another application.");
        } catch(ConnectException unavailable) { return false; }
    }

    private static String java() {
        return Path.of(System.getProperty("java.home"),"bin",HostPlatform.current().javaBinary).toString();
    }

    private static Process start(Path data, String slot) throws IOException,InterruptedException {
        Path base=Path.of("target/monitor-1.0.jar").toAbsolutePath();
        var command=new java.util.ArrayList<String>();
        command.add(java());
        String version=BASE;
        Path jar=base;
        if(System.getProperty("portkit.data")!=null) {
            command.add("-Dportkit.installed=true");
            command.add("-Dportkit.base="+BASE);
            command.add("-Dportkit.bootstrap="+base);
            if(slot!=null) {
                if(!slot.matches("[0-9]+[.][0-9]+[.][0-9]+-[0-9]+")) throw new IOException("Invalid update slot");
                jar=releases(data).resolve(slot).resolve("monitor.jar");
                version=slot.split("-")[0];
                command.add("-Dportkit.version="+version);
            }
        }
        command.add("-jar");
        command.add(jar.toString());
        var process=new ProcessBuilder(command).directory(data.toFile())
            .redirectOutput(ProcessBuilder.Redirect.appendTo(data.resolve("monitor.log").toFile()))
            .redirectErrorStream(true).start();
        try {
            long deadline=System.nanoTime()+Duration.ofSeconds(45).toNanos();
            while(process.isAlive() && System.nanoTime()<deadline) {
                if(ready() && version.equals(get("api/updates/version")) && process.isAlive()) return process;
                Thread.sleep(350);
            }
            throw new IOException("PortKit did not start. Check "+data.resolve("monitor.log"));
        } catch (IOException | InterruptedException ex) {
            process.destroyForcibly();
            process.waitFor(10,TimeUnit.SECONDS);
            throw ex;
        }
    }

    public static void schedule(String slot) throws IOException {
        Path base=Path.of(System.getProperty("portkit.bootstrap"));
        Path data=Path.of("").toAbsolutePath();
        new ProcessBuilder(java(),"-Dportkit.data="+data,"-jar",base.toString(),"--activate",slot,
                Long.toString(ProcessHandle.current().pid()))
            .directory(base.getParent().getParent().toFile())
            .redirectOutput(ProcessBuilder.Redirect.appendTo(data.resolve("monitor.log").toFile()))
            .redirectErrorStream(true).start();
    }

    private static String current(Path marker) throws IOException {
        return Files.exists(marker)?Files.readString(marker).strip():null;
    }

    public static void activate(String slot,long pid) throws Exception {
        var old=ProcessHandle.of(pid);
        if(old.isPresent()) old.get().onExit().get(90,TimeUnit.SECONDS);
        Path data=Path.of(System.getProperty("portkit.data"));
        Path marker=releases(data).resolve("current");
        String previous=current(marker);
        if(ready()) throw new IOException("Another monitor is running.");
        Process trial=null;
        try {
            trial=start(data,slot);
            Path next=Files.createTempFile(marker.getParent(),"activate-", ".tmp");
            Files.writeString(next,slot);
            Files.move(next,marker,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ex) {
            if(trial!=null) trial.destroyForcibly().waitFor(10,TimeUnit.SECONDS);
            System.err.println("Update failed. Restoring previous release: "+ex);
            start(data,previous);
        }
    }

    public static void launch(boolean browse) throws Exception {
        var host=HostPlatform.current();
        System.out.println("Detected "+host.label+" ("+System.getProperty("os.arch")+")");
        if(!ready()) {
            System.out.println("Starting PortKit Monitor...");
            Path data=Path.of(System.getProperty("portkit.data",".")).toAbsolutePath().normalize();
            Files.createDirectories(data);
            if(System.getProperty("portkit.data")!=null && System.getenv("PORTKIT_UPDATE_DIR")==null) {
                try { Files.createDirectories(Path.of(System.getProperty("user.home"),"PortKit Updates")); }
                catch(IOException e) { System.err.println("Create the PortKit Updates folder manually to receive releases."); }
            }
            start(data,System.getProperty("portkit.data")==null?null:current(releases(data).resolve("current")));
        }
        System.out.println("PortKit Monitor is running at "+HOME);
        if(browse) {
            try {
                switch(host) {
                    case WINDOWS -> java.awt.Desktop.getDesktop().browse(HOME);
                    case MAC -> new ProcessBuilder("/usr/bin/open",HOME.toString()).start();
                    case LINUX -> new ProcessBuilder("xdg-open",HOME.toString()).start();
                }
            } catch(IOException | UnsupportedOperationException e) {
                System.out.println("Open "+HOME+" in your browser.");
            }
        }
    }
}
