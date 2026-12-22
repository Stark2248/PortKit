package local.portkit.model;

public record DropRequest(boolean confirmed, String port, boolean deleteData, String typedPort) {}
