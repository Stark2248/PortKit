package local.portkit.integration;

import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class DockerClient {
    public static final String KAFKA_UI_IMAGE=ImagePuller.UI;
    public static String project(String path) {
        try {
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(path.getBytes(StandardCharsets.UTF_8));
            return "portkit-"+HexFormat.of().formatHex(hash,0,6);
        } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public String compose(Path dir,String compose,String action) {
        return compose(dir,compose,action,event->{});
    }

    public String compose(Path dir,String compose,String action,Consumer<PullProgress> progress) {
        // Docker selects the native manifest on the engine, which may differ from the JVM host.
        if(action.equals("up")) {
            validatePlatform(call("version","--format","{{.Server.Os}}/{{.Server.Arch}}"));
            var puller=new ImagePuller(this);
            try {
                for(var service:new ObjectMapper().readTree(compose).path("services"))
                    puller.ensure(service.get("image").asText(),progress);
            } catch(IOException ex) { throw new IllegalStateException("Invalid Compose template."); }
            progress.accept(PullProgress.stage("starting"));
        }
        var args=new ArrayList<>(List.of("compose","-p",project(dir.toString()),"-f","-"));
        args.addAll(switch(action) {
            case "up" -> List.of("up","-d","--pull","never","--wait","--wait-timeout","180","--remove-orphans");
            case "down" -> List.of("down","--remove-orphans");
            case "status" -> List.of("ps","-a");
            case "logs" -> List.of("logs","--tail","80");
            case "config" -> List.of("config");
            default -> throw new IllegalArgumentException("Unknown Compose action.");
        });
        return run(dir,compose,action.equals("up")?360:90,args.toArray(String[]::new));
    }

    static void validatePlatform(String platform) {
        if(!platform.startsWith("linux/"))
            throw new IllegalStateException("PortKit requires Linux containers. Switch Docker to Linux containers.");
    }

    static int timeout(String... args) {
        return switch(args[0]) {
            // Longer than every stop_grace_period (up to 60s) so graceful DB shutdown can finish.
            case "restart","stop","start" -> 90;
            case "run" -> 600;
            default -> 30;
        };
    }

    public String call(String... args) { return run(null,"",timeout(args),args); }

    public void ensureImage(String image) { new ImagePuller(this).ensure(image,event->{}); }

    public void ensureKafkaUiImage() {
        new ImagePuller(this).ensureUi(event->{});
    }

    void build(String dockerfile,String image) {
        run(null,dockerfile,600,"build","--pull=false","--tag",image,"-");
    }

    private String run(Path dir,String input,int seconds,String... args) {
        return execute(dir,input,seconds,null,args);
    }

    void stream(String input, Consumer<String> listener, String... args) {
        execute(null,input,900,listener,args);
    }

    public record Fed(int exit,String errors) {}

    /** Streams input to a command in a container. Its errors describe the caller's own script. */
    public Fed feed(InputStream input,String... args) { return feed("seed file",input,args); }

    /** Writes a command's output straight to a file, because data can be larger than memory. */
    public boolean drain(Path output,String... args) {
        var command=new ArrayList<>(List.of("docker"));
        command.addAll(List.of(args));
        Process process=null;
        try {
            process=new ProcessBuilder(command).redirectOutput(output.toFile()).start();
            process.getOutputStream().close();
            var errors=read(process.getErrorStream(),line->{});
            if(!process.waitFor(60,TimeUnit.MINUTES)) throw new IllegalStateException("Copying the data took more than 60 minutes and was stopped.");
            errors.get(5,TimeUnit.SECONDS);
            return process.exitValue()==0;
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Docker request interrupted.");
        } catch(IOException|ExecutionException|TimeoutException e) {
            throw new IllegalStateException("The data was not copied completely. Check the Docker engine and the free disk space on this computer.",e);
        } finally {
            if(process!=null && process.isAlive()) process.destroy();
        }
    }

    public Fed feed(String what,InputStream input,String... args) {
        var command=new ArrayList<>(List.of("docker"));
        command.addAll(List.of(args));
        Process process=null;
        try {
            process=new ProcessBuilder(command).start();
            var output=read(process.getInputStream(),line->{});
            var errors=read(process.getErrorStream(),line->{});
            var sink=process.getOutputStream();
            var writer=new FutureTask<>(()->{
                // The client closes its input at the first bad statement. The exit code reports that.
                try(sink) { input.transferTo(sink); }
                return null;
            });
            Thread.startVirtualThread(writer);
            if(!process.waitFor(30,TimeUnit.MINUTES)) throw new IllegalStateException("Loading the "+what+" took more than 30 minutes and was stopped.");
            output.get(5,TimeUnit.SECONDS);
            if(process.exitValue()==0) writer.get(5,TimeUnit.SECONDS);
            return new Fed(process.exitValue(),errors.get(5,TimeUnit.SECONDS));
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Docker request interrupted.");
        } catch(IOException|ExecutionException|TimeoutException e) {
            throw new IllegalStateException("The "+what+" was not sent completely. Check the Docker engine and try again.",e);
        } finally {
            if(process!=null && process.isAlive()) process.destroy();
        }
    }

    private static FutureTask<String> read(InputStream stream, Consumer<String> listener) {
        var task=new FutureTask<>(()->{
            try(stream) {
                if(listener==null) return new String(stream.readAllBytes(),StandardCharsets.UTF_8).strip();
                var reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8));
                var tail=new StringBuilder();
                for(String line;(line=reader.readLine())!=null;) {
                    listener.accept(line);
                    tail.append(line).append('\n');
                    if(tail.length()>16384) tail.delete(0,tail.length()-16384);
                }
                return tail.toString();
            }
        });
        Thread.startVirtualThread(task);
        return task;
    }

    private String execute(Path dir,String input,int seconds,Consumer<String> listener,String... args) {
        var command=new ArrayList<String>();
        command.add("docker");
        command.addAll(List.of(args));
        var builder=new ProcessBuilder(command).redirectErrorStream(listener!=null);
        builder.environment().put("COMPOSE_DISABLE_ENV_FILE","1");
        if(dir!=null) builder.directory(dir.toFile());
        Process process=null;
        try {
            process=builder.start();
            var reader=read(process.getInputStream(),listener);
            var errors=read(process.getErrorStream(),line->{});
            IOException writeError=null;
            try(var sink=process.getOutputStream()) { sink.write(input.getBytes(StandardCharsets.UTF_8)); }
            catch(IOException e) { writeError=e; }
            if(!process.waitFor(seconds,TimeUnit.SECONDS)) {
                if(listener!=null) throw DockerFailure.from("download timed out","pull");
                throw new IllegalStateException("Docker "+args[0]+" timed out. Check Docker’s status and container logs.");
            }
            String output=reader.get(5,TimeUnit.SECONDS);
            if(process.exitValue()!=0)
                throw DockerFailure.from(listener!=null ? output : errors.get(5,TimeUnit.SECONDS),listener!=null?"pull":args[0]);
            if(writeError!=null) throw writeError;
            return output;
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Docker request interrupted.");
        } catch(IOException|ExecutionException|TimeoutException e) {
            throw new IllegalStateException("Cannot communicate with Docker. Check the Docker engine and the Docker CLI.",e);
        } finally {
            if(process!=null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroy);
                process.destroy();
            }
        }
    }

    public static String baseImage(String image) {
        return switch(image) {
            case ImagePuller.REDIS_BUNDLE -> ImagePuller.REDIS;
            case ImagePuller.BUNDLE -> ImagePuller.BROKER;
            default -> image;
        };
    }
}
