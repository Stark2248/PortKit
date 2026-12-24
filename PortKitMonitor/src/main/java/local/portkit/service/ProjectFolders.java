package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.*;
import java.util.stream.Stream;

/** Manages the monitor's own dashboard project folders under projects/. */
final class ProjectFolders {
    static final Path ROOT=Path.of("projects").toAbsolutePath().normalize();

    private ProjectFolders() {}

    /**
     * Remove a dashboard project folder only when it is a direct child of projects/,
     * contains no symlinks and holds nothing but the expected single-service manifest.
     * CLI project folders are never touched.
     */
    static boolean cleanup(Path dir,ObjectMapper json,String service,String port) {
        return cleanup(ROOT,dir,json,service,port);
    }

    static boolean cleanup(Path root,Path dir,ObjectMapper json,String service,String port) {
        try {
            if(Files.isSymbolicLink(root) || !Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS)) return false;
            // Docker reports resolved paths, so compare both sides after resolving parent links.
            Path normalized=dir.toAbsolutePath().normalize();
            if(!root.toRealPath().equals(normalized.getParent().toRealPath())
                || !normalized.toRealPath().getParent().equals(root.toRealPath())) return false;
            Path manifest=normalized.resolve("portkit.json");
            if(!Files.isRegularFile(manifest,LinkOption.NOFOLLOW_LINKS)) return false;
            try(Stream<Path> entries=Files.list(normalized)) {
                if(entries.count()!=1) return false;
            }
            var expected=json.createArrayNode().add(service+":"+port);
            if(!expected.equals(json.readTree(Files.readString(manifest)))) return false;
            Files.delete(manifest);
            Files.delete(normalized);
            return true;
        } catch(IOException e) {
            return false;
        }
    }
}
