package local.portkit.service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import static java.nio.file.StandardOpenOption.*;

final class UsageStore {
    private static final long DAY = 86_400_000L;
    // v1: epoch millis, state flags, CPU %, memory MiB and disk MiB. NaN means unavailable.
    private static final int SIZE = Long.BYTES + 1 + 3 * Float.BYTES;
    private final Path directory;
    private Set<String> previous = Set.of();
    private long cleanedDay = -1;

    UsageStore(Path directory) { this.directory = directory; }

    private Path file(String id, long day) {
        return directory.resolve(day + "-" + id + ".v1");
    }

    private void prune(long today) throws IOException {
        if (today == cleanedDay) return;
        Files.createDirectories(directory);
        try (var files = Files.newDirectoryStream(directory, "*.v1")) {
            for (var path : files) {
                String name = path.getFileName().toString();
                if (name.matches("[0-9]{1,10}-[0-9a-f]{64}[.]v1")
                        && Long.parseLong(name.substring(0, name.indexOf('-'))) < today - 30)
                    Files.deleteIfExists(path);
            }
        }
        cleanedDay = today;
    }

    synchronized boolean append(Map<String,ResourceMonitor.Point> points, long now) {
        long day = now / DAY;
        boolean saved = true;
        try { prune(day); }
        catch (IOException e) { saved = false; }
        var written = new HashSet<String>();
        for (var entry : points.entrySet()) {
            String id = entry.getKey();
            if (!id.matches("[0-9a-f]{64}")) continue;
            var p = entry.getValue();
            int flags = (p.running() ? 1 : 0) | (previous.contains(id) ? 2 : 0);
            var record = ByteBuffer.allocate(SIZE).putLong(p.time()).put((byte) flags)
                .putFloat(value(p.cpu())).putFloat(value(p.memory())).putFloat(value(p.disk())).flip();
            try (var channel = FileChannel.open(file(id, day), CREATE, WRITE, LinkOption.NOFOLLOW_LINKS)) {
                // Overwrite a partial final record left by an interrupted write.
                channel.position(channel.size() / SIZE * SIZE);
                while (record.hasRemaining()) channel.write(record);
                written.add(id);
            } catch (IOException e) { saved = false; }
        }
        previous = written;
        return saved;
    }

    private static float value(Double v) { return v == null ? Float.NaN : v.floatValue(); }
    private static Double reading(float v) { return Float.isFinite(v) ? (double) v : null; }

    synchronized ServiceUsage read(String id, int minutes, long now) {
        if (!id.matches("[0-9a-f]{64}") || !Set.of(5,15,60,1440,10080,43200).contains(minutes))
            throw new IllegalArgumentException("Unknown server or usage range.");
        long cutoff = now - minutes * 60_000L;
        var totals = new ServiceUsage.Totals();
        var buffer = ByteBuffer.allocate(SIZE * 1024);
        for (long day = cutoff / DAY; day <= now / DAY; day++) {
            try (var channel = FileChannel.open(file(id, day), READ, LinkOption.NOFOLLOW_LINKS)) {
                buffer.clear();
                while (channel.read(buffer) != -1) {
                    buffer.flip();
                    while (buffer.remaining() >= SIZE) {
                        long time = buffer.getLong();
                        int flags = buffer.get();
                        float cpu = buffer.getFloat(), memory = buffer.getFloat(), disk = buffer.getFloat();
                        if (time >= cutoff && time <= now)
                            totals.add(new ResourceMonitor.Point(time, reading(cpu), reading(memory),
                                reading(disk), 0, (flags & 1) != 0), (flags & 2) != 0);
                    }
                    buffer.compact();
                }
            } catch (NoSuchFileException missing) {
                // This server may have no observations on a given day.
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read local usage history.");
            }
        }
        return totals.result();
    }
}
