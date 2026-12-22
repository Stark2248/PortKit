package local.portkit.platform;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class HostPlatformTest {
    @TempDir Path home;

    @Test void detectsJvmHost() {
        assertEquals(HostPlatform.WINDOWS,HostPlatform.detect("Windows 11"));
        assertEquals(HostPlatform.MAC,HostPlatform.detect("Mac OS X"));
        assertEquals(HostPlatform.MAC,HostPlatform.detect("Darwin"));
        assertEquals(HostPlatform.LINUX,HostPlatform.detect("Linux"));
        assertThrows(IllegalStateException.class,()->HostPlatform.detect("unknown"));
        assertTrue(Files.exists(Path.of(System.getProperty("java.home"),"bin",HostPlatform.current().javaBinary)));
    }

    private Path executable(String name) throws Exception {
        Path file=home.resolve(name);
        Files.createDirectories(file.getParent());
        Files.createFile(file);
        file.toFile().setExecutable(true);
        return file;
    }

    @Test void windowsInstallPaths() throws Exception {
        var apps=new DesktopApps(HostPlatform.WINDOWS,home,Map.of("ProgramFiles",home.toString()));
        var pg=executable("pgAdmin 4/runtime/pgAdmin4.exe");
        assertEquals(pg,apps.find("pgadmin").orElseThrow());
        assertEquals(List.of(pg.toString()),apps.command(pg));
    }

    @Test void macBundlesAndDbeaverArguments() throws Exception {
        var apps=new DesktopApps(HostPlatform.MAC,home,Map.of());
        var bundle=executable("Applications/pgAdmin 4.app/Contents/Info.plist").getParent().getParent();
        assertEquals(bundle,apps.find("pgadmin").orElseThrow());
        assertEquals(List.of("/usr/bin/open","-a",bundle.toString()),apps.command(bundle));
        var binary=executable("Applications/DBeaver.app/Contents/MacOS/dbeaver");
        assertEquals(binary,apps.find("dbeaver").orElseThrow());
        assertEquals(List.of(binary.toString(),"-con","name=PortKit 5432"),apps.command(binary,"-con","name=PortKit 5432"));
    }

    @Test void linuxSearchAndSqlDeveloperOverride() throws Exception {
        var sql=executable("Oracle SQL Developer/sqldeveloper.sh");
        var apps=new DesktopApps(HostPlatform.LINUX,home,Map.of("PATH",home.toString(),
            "SQLDEVELOPER_HOME",sql.getParent().toString()));
        assertEquals(sql,apps.find("sqldeveloper").orElseThrow());
        assertEquals(executable("dbvis"),apps.find("dbvis").orElseThrow());
        assertTrue(apps.find("../unknown").isEmpty());
    }
}
