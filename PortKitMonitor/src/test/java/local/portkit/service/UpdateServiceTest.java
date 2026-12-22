package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class UpdateServiceTest {
    @TempDir Path folder;
    private final ObjectMapper json=new ObjectMapper();
    private KeyPair keys;
    private UpdateService updates;

    @BeforeEach void setup() throws Exception {
        keys=KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        updates=new UpdateService(json,folder,keys.getPublic());
    }

    private Path release(String version) throws Exception {
        var metadata=json.writeValueAsBytes(new UpdateService.Metadata(1,version,"Changes",1));
        var bytes=new ByteArrayOutputStream();
        var out=new DataOutputStream(bytes);
        out.writeInt(metadata.length);
        out.write(metadata);
        out.write(new byte[]{1,2});
        Signature signer=Signature.getInstance("Ed25519");
        signer.initSign(keys.getPrivate());
        signer.update(bytes.toByteArray());
        Path file=folder.resolve("PortKit-"+version+".portkit");
        Files.write(file,signer.sign());
        return Files.write(file,bytes.toByteArray(),StandardOpenOption.APPEND);
    }

    @Test void highestNewerVersionOnly() throws Exception {
        release("1.1.0");
        release("1.2.0");
        assertNull(updates.check().available());
        release("1.2.9");
        release("1.2.10");
        assertEquals("1.2.10",updates.check().available().version());
    }

    @Test void rejectsTamperingAndRenaming() throws Exception {
        Path file=release("1.3.0");
        Path renamed=Files.move(file,folder.resolve("PortKit-1.4.0.portkit"));
        assertThrows(IOException.class,updates::check);
        Files.write(renamed,new byte[]{7},StandardOpenOption.APPEND);
        assertThrows(GeneralSecurityException.class,updates::check);
    }

    @Test void filePreviewIsIndependentOfFolderAndRejectsOldOrInvalidBytes() throws Exception {
        var file=release("1.3.0");
        release("1.4.0");
        var data=Files.readAllBytes(file);
        assertEquals("1.3.0",updates.upload(new ByteArrayInputStream(data)).available().version());
        assertEquals("1.4.0",updates.check().available().version());
        data[data.length-1]^=1;
        assertThrows(GeneralSecurityException.class,()->updates.upload(new ByteArrayInputStream(data)));
        byte[] old=Files.readAllBytes(release("1.2.0"));
        assertThrows(IllegalStateException.class,()->updates.upload(new ByteArrayInputStream(old)));
        assertThrows(IllegalStateException.class,()->updates.upload(InputStream.nullInputStream()));
    }
}
