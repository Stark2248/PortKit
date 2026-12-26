package local.portkit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * Stores user-defined project workspaces in a local JSON file without modifying
 * Docker labels, Compose project names, volumes, or portkit.json manifests.
 */
@Service
public class WorkspaceService {
    public record Workspace(String id, String name, String description, String color, List<String> serverIds,
                            Set<String> releasedIds) {}
    public record WorkspaceRequest(String name, String description, String color) {}
    record Stored(List<Workspace> workspaces) {}

    private static final String DEFAULT_COLOR = "#6355d8";
    private static final int MAX_NAME = 60;
    private static final int MAX_DESCRIPTION = 200;

    private final ObjectMapper json;
    private final Path file;
    private final List<Workspace> workspaces = new ArrayList<>();

    @Autowired
    public WorkspaceService(ObjectMapper json) {
        this(json, Path.of("portkit-workspaces.json"));
    }

    WorkspaceService(ObjectMapper json, Path file) {
        this.json = json;
        this.file = file;
        load();
    }

    private void load() {
        if (file == null || !Files.exists(file)) return;
        try {
            var stored = json.readValue(Files.readAllBytes(file), Stored.class);
            if (stored != null && stored.workspaces() != null) {
                for (var ws : stored.workspaces()) {
                    if (ws == null || ws.id() == null || ws.id().isBlank() || ws.name() == null || ws.name().isBlank()) continue;
                    var ids = ws.serverIds() == null ? new ArrayList<String>() : new ArrayList<>(new LinkedHashSet<>(
                        ws.serverIds().stream().filter(Objects::nonNull).filter(s -> !s.isBlank()).toList()));
                    var released = ws.releasedIds() == null ? new HashSet<String>() : new HashSet<>(ws.releasedIds());
                    released.retainAll(ids);
                    workspaces.add(new Workspace(ws.id(), ws.name().trim(), cleanDescription(ws.description()),
                        cleanColor(ws.color()), ids, released));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            workspaces.clear();
        }
    }

    private void save() {
        if (file == null) return;
        Path temp = null;
        try {
            Path target = file.toAbsolutePath();
            Files.createDirectories(target.getParent());
            temp = Files.createTempFile(target.getParent(), "workspaces-", ".tmp");
            Files.write(temp, json.writeValueAsBytes(new Stored(workspaces)));
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            // Never use unsaved removals to decide that a shared container can stop.
            workspaces.clear();
            load();
            throw new IllegalStateException("Could not save workspaces. Check write access to the monitor data folder.");
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (IOException ignored) {}
            }
        }
    }

    public synchronized List<Workspace> list() {
        return workspaces.stream()
            .map(WorkspaceService::copy)
            .toList();
    }

    public synchronized Workspace create(WorkspaceRequest request) {
        String name = cleanName(request == null ? null : request.name());
        ensureUniqueName(name, null);
        var ws = new Workspace(
            UUID.randomUUID().toString(),
            name,
            cleanDescription(request.description()),
            cleanColor(request.color()),
            new ArrayList<>(), new HashSet<>()
        );
        workspaces.add(ws);
        save();
        return copy(ws);
    }

    public synchronized Workspace update(String id, WorkspaceRequest request) {
        int index = indexOf(id);
        String name = cleanName(request == null ? null : request.name());
        ensureUniqueName(name, id);
        var existing = workspaces.get(index);
        var updated = new Workspace(
            existing.id(),
            name,
            cleanDescription(request.description()),
            cleanColor(request.color()),
            new ArrayList<>(existing.serverIds()), new HashSet<>(existing.releasedIds())
        );
        workspaces.set(index, updated);
        save();
        return copy(updated);
    }

    public synchronized void delete(String id) {
        int index = indexOf(id);
        workspaces.remove(index);
        save();
    }

    public synchronized List<Workspace> assign(String serverId, String workspaceId) {
        return assign(serverId, workspaceId, false);
    }

    public synchronized List<Workspace> assign(String serverId, String workspaceId, boolean remove) {
        if (serverId == null || serverId.isBlank()) {
            throw new IllegalArgumentException("Select a server to assign.");
        }
        String cleanServerId = serverId.trim();
        Workspace target = null;
        if (workspaceId != null && !workspaceId.isBlank()) {
            target = workspaces.get(indexOf(workspaceId.trim()));
        }
        if (remove && target == null) throw new IllegalArgumentException("Select a workspace to unlink.");
        for (var ws : workspaces) {
            if (target != null && ws != target) continue;
            if (target == null || remove) {
                ws.serverIds().remove(cleanServerId);
                ws.releasedIds().remove(cleanServerId);
            } else if (!ws.serverIds().contains(cleanServerId)) {
                ws.serverIds().add(cleanServerId);
            }
        }
        save();
        return list();
    }

    public record ActionResult(List<String> keptRunning, List<String> failed) {}

    // Serialize membership changes with the last-user check and the Docker operation.
    public synchronized ActionResult change(String id, String action, List<String> ids, ServerService servers) {
        var ws = workspaces.get(indexOf(id));
        if (!("start".equals(action) || "stop".equals(action)) || ids == null || ids.isEmpty()
                || !ws.serverIds().containsAll(ids))
            throw new IllegalArgumentException("Check the workspace membership and refresh.");
        var inventory = servers.list();
        var kept = new ArrayList<String>();
        var failed = new ArrayList<String>();
        boolean start = action.equals("start");
        // Record demand before starting Docker, including when the service is already running.
        if (start && ws.releasedIds().removeAll(ids)) save();
        for (String server : new LinkedHashSet<>(ids)) {
            var row = inventory.get(server);
            if (row == null) { failed.add(server); continue; }
            String state = row.path("state").asText();
            boolean running = "running".equals(state);
            boolean stopped = "exited".equals(state) || "created".equals(state);
            if (!running && !stopped) { failed.add(server); continue; }
            boolean needed = workspaces.stream().anyMatch(other -> other != ws
                && other.serverIds().contains(server) && !other.releasedIds().contains(server));
            try {
                if (start && stopped) servers.action(server, "start");
                if (!start && running) {
                    if (needed) kept.add(server);
                    else servers.action(server, "stop");
                }
                if (!start) ws.releasedIds().add(server);
            } catch (IllegalArgumentException | IllegalStateException e) {
                failed.add(server);
            }
        }
        if (!start) save();
        return new ActionResult(kept, failed);
    }

    public synchronized List<String> serverIds(String id) {
        return List.copyOf(workspaces.get(indexOf(id)).serverIds());
    }

    public JsonNode kit(String id, String framework, ProvisioningService provisioning) {
        return provisioning.workspaceKit(serverIds(id), framework);
    }

    private int indexOf(String id) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("Workspace not found.");
        for (int i = 0; i < workspaces.size(); i++) {
            if (workspaces.get(i).id().equals(id)) return i;
        }
        throw new IllegalArgumentException("Workspace not found.");
    }

    private void ensureUniqueName(String name, String ignoreId) {
        for (var ws : workspaces) {
            if (ws.id().equals(ignoreId)) continue;
            if (ws.name().equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("A workspace named \"" + name + "\" already exists.");
            }
        }
    }

    private static String cleanName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Enter a workspace name.");
        if (name.length() > MAX_NAME) throw new IllegalArgumentException("Workspace name must be " + MAX_NAME + " characters or fewer.");
        return name;
    }

    private static String cleanDescription(String raw) {
        String desc = raw == null ? "" : raw.trim();
        if (desc.length() > MAX_DESCRIPTION) {
            throw new IllegalArgumentException("Description must be " + MAX_DESCRIPTION + " characters or fewer.");
        }
        return desc;
    }

    private static String cleanColor(String raw) {
        String color = raw == null ? "" : raw.trim();
        if (color.isEmpty()) return DEFAULT_COLOR;
        if (!color.matches("#[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("Choose a valid hex color.");
        }
        return color.toLowerCase(Locale.ROOT);
    }

    private static Workspace copy(Workspace ws) {
        return new Workspace(ws.id(), ws.name(), ws.description(), ws.color(), List.copyOf(ws.serverIds()),
            Set.copyOf(ws.releasedIds()));
    }
}
