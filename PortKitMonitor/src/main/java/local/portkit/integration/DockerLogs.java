package local.portkit.integration;

import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

@Component
public class DockerLogs {
    public interface Sink { void send(List<String> lines) throws IOException; }
    private static final int MAX_LINE=16384;
    private static final Pattern TIMESTAMP=Pattern.compile("^\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d(?:\\.\\d+)?Z ");
    private static final Pattern ESCAPES=Pattern.compile("\\x1B\\[[0-?]*[ -/]*[@-~]|[\\p{Cntrl}&&[^\\t]]");

    // Bound memory even if a container writes a very long line without a newline.
    static String next(Reader reader) throws IOException {
        var line=new StringBuilder();
        int ch;
        boolean truncated=false;
        while((ch=reader.read())!=-1 && ch!='\n') {
            if(line.length()<MAX_LINE) line.append((char)ch);
            else truncated=true;
        }
        if(ch==-1 && line.isEmpty()) return null;
        return ESCAPES.matcher(line).replaceAll("")+(truncated?" … [truncated]":"");
    }

    public void read(String id,boolean follow,Sink sink) throws IOException {
        if(!id.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid container ID.");
        var args=new ArrayList<>(List.of("docker","logs","--timestamps","--tail","500"));
        if(follow) args.add("--follow");
        args.add(id);
        Process process;
        try {
            // Docker forwards the container's stdout and stderr on separate descriptors.
            process=new ProcessBuilder(args).redirectErrorStream(true).start();
        } catch(IOException e) { throw new IllegalStateException("Cannot start Docker. Check your Docker CLI."); }
        var queue=new ArrayBlockingQueue<String>(256);
        var pump=new FutureTask<Void>(()->{
            try(var reader=process.inputReader(StandardCharsets.UTF_8)) {
                for(String line;(line=next(reader))!=null;) {
                    // Only Docker-timestamped records belong to the container, not CLI diagnostics.
                    if(TIMESTAMP.matcher(line).find()) queue.put(line);
                }
            }
            return null;
        });
        var thread=Thread.startVirtualThread(pump);
        try {
            while(!pump.isDone() || !queue.isEmpty()) {
                String first=queue.poll(follow?2:1,TimeUnit.SECONDS);
                var batch=new ArrayList<String>();
                if(first!=null) {
                    batch.add(first);
                    queue.drainTo(batch,63);
                }
                // Empty batches detect disconnected clients even on quiet containers.
                sink.send(batch);
            }
            pump.get();
            if(!process.waitFor(5,TimeUnit.SECONDS) || process.exitValue()!=0)
                throw new IllegalStateException("Docker could not read this container’s logs. Check the container and Docker logging driver.");
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Log stream interrupted.");
        } catch(ExecutionException e) {
            throw new IllegalStateException("Docker stopped sending logs. Reconnect to try again.");
        } finally {
            thread.interrupt();
            if(process.isAlive()) process.destroyForcibly();
        }
    }
}
