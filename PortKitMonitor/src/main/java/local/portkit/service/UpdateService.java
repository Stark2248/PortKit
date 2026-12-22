package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.launcher.MonitorLauncher;
import org.springframework.stereotype.Service;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class UpdateService {
    private static final int MAX = 64 * 1024 * 1024;
    private static final Pattern NAME = Pattern.compile("PortKit-([0-9]{1,6}[.][0-9]{1,6}[.][0-9]{1,6})[.]portkit");
    private final Path folder;
    private final PublicKey key;
    private final ObjectMapper json;
    // Keep just one bounded, verified upload. Never write to a user's shared release folder.
    private Bundle uploaded;
    private long uploadedAt;

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay=60000)
    synchronized void expirePreview() {
        if (uploaded!=null && System.nanoTime()-uploadedAt >= java.time.Duration.ofMinutes(15).toNanos())
            uploaded=null;
    }
    public record Metadata(int format, String version, String notes, int monitorBytes) {}
    public record Check(String current, String folder, boolean installed, Metadata available, String fingerprint) {}
    private record Bundle(Metadata info, String fingerprint, byte[] bytes, int offset) {}

    @org.springframework.beans.factory.annotation.Autowired
    public UpdateService(ObjectMapper json) throws Exception {
        this(json, Path.of(System.getenv().getOrDefault("PORTKIT_UPDATE_DIR",
            Path.of(System.getProperty("user.home"),"PortKit Updates").toString())), publicKey());
    }

    UpdateService(ObjectMapper json, Path folder, PublicKey key) {
        this.json=json;
        this.folder=folder.toAbsolutePath();
        this.key=key;
    }

    private static PublicKey publicKey() throws Exception {
        try (var in=UpdateService.class.getResourceAsStream("/release.pub")) {
            byte[] der=Base64.getMimeDecoder().decode(in.readAllBytes());
            return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(der));
        }
    }

    static int compare(String a, String b) {
        return Arrays.compare(Arrays.stream(a.split("[.]")).mapToInt(Integer::parseInt).toArray(),
            Arrays.stream(b.split("[.]")).mapToInt(Integer::parseInt).toArray());
    }

    private Bundle latest() throws IOException, GeneralSecurityException {
        if (Files.notExists(folder)) return null;
        String latest=MonitorLauncher.version();
        Path candidate=null;
        try (var entries=Files.newDirectoryStream(folder,"PortKit-*.portkit")) {
            for (Path entry: entries) {
                var match=NAME.matcher(entry.getFileName().toString());
                if (!match.matches() || !Files.isRegularFile(entry,LinkOption.NOFOLLOW_LINKS)) continue;
                String v=match.group(1);
                if (compare(v,latest)>0) { latest=v; candidate=entry; }
            }
        }
        if (candidate==null) return null;
        try (var in=Files.newInputStream(candidate,LinkOption.NOFOLLOW_LINKS)) {
            var bundle=verify(in.readNBytes(MAX+1));
            if (!latest.equals(bundle.info().version())) throw new IOException("Release filename mismatch");
            return bundle;
        }
    }

    private Bundle verify(byte[] bytes) throws IOException, GeneralSecurityException {
        if (bytes.length>MAX) throw new IllegalStateException("Choose a PortKit update file up to 64 MiB.");
        if (bytes.length<69) throw new IllegalStateException("This file is not a complete PortKit update.");
        var verifier=Signature.getInstance("Ed25519");
        verifier.initVerify(key);
        verifier.update(bytes,64,bytes.length-64);
        if (!verifier.verify(bytes,0,64)) throw new SignatureException();
        int length=ByteBuffer.wrap(bytes,64,4).getInt();
        if (length<1 || length>16384 || length>bytes.length-68) throw new IOException("Invalid metadata");
        Metadata meta=json.readValue(bytes,68,length,Metadata.class);
        if (meta.format()!=1 || meta.version()==null || !NAME.matcher("PortKit-"+meta.version()+".portkit").matches() ||
                meta.monitorBytes()<1 ||
                meta.monitorBytes()>=bytes.length-68-length) throw new IOException("Incompatible release");
        if (compare(meta.version(),MonitorLauncher.version())<=0)
            throw new IllegalStateException("Choose a release newer than "+MonitorLauncher.version()+".");
        return new Bundle(meta,HexFormat.of().formatHex(bytes,0,64),bytes,68+length);
    }

    public synchronized Check check() throws IOException, GeneralSecurityException {
        return describe(latest());
    }

    public synchronized Check upload(InputStream input) throws IOException, GeneralSecurityException {
        uploaded=null;
        uploaded=verify(input.readNBytes(MAX+1));
        uploadedAt=System.nanoTime();
        return describe(uploaded);
    }

    private Check describe(Bundle bundle) {
        return new Check(MonitorLauncher.version(),folder.toString(),Boolean.getBoolean("portkit.installed"),
            bundle==null?null:bundle.info(),bundle==null?null:bundle.fingerprint());
    }

    public synchronized String stage(String fingerprint,boolean fromUpload) throws IOException, GeneralSecurityException {
        if (!Boolean.getBoolean("portkit.installed")) throw new IllegalStateException("Install PortKit to apply updates.");
        expirePreview();
        var bundle=fromUpload ? uploaded : latest();
        if (bundle==null || !bundle.fingerprint().equals(fingerprint))
            throw new IllegalStateException("The release changed. Select the file or check again before installing.");
        if (fromUpload) bundle=verify(bundle.bytes());
        Path root=MonitorLauncher.releases(Path.of("."));
        Files.createDirectories(root);
        String version=bundle.info().version();
        Path stage=Files.createTempDirectory(root,version+"-");
        int split=bundle.offset()+bundle.info().monitorBytes();
        try(var monitor=Files.newOutputStream(stage.resolve("monitor.jar"));
            var cli=Files.newOutputStream(stage.resolve("portkit.jar"))) {
            monitor.write(bundle.bytes(),bundle.offset(),split-bundle.offset());
            cli.write(bundle.bytes(),split,bundle.bytes().length-split);
        }
        return stage.getFileName().toString();
    }
}
