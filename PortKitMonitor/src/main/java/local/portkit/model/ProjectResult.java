package local.portkit.model;

public record ProjectResult(String text, String filename, String containerId, String port) {
    public static ProjectResult output(String text) {
        return new ProjectResult(text, null, null, null);
    }
}
