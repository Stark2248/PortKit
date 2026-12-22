package local.portkit.platform;

import java.util.Locale;

public enum HostPlatform {
    WINDOWS("Windows", "javaw.exe", "Start PortKit Monitor.cmd"),
    MAC("macOS", "java", "Start PortKit Monitor.command"),
    LINUX("Linux", "java", "sh start-monitor.sh");

    public final String label;
    public final String javaBinary;
    public final String launcher;

    HostPlatform(String label, String javaBinary, String launcher) {
        this.label = label;
        this.javaBinary = javaBinary;
        this.launcher = launcher;
    }

    public static HostPlatform current() {
        return detect(System.getProperty("os.name"));
    }

    static HostPlatform detect(String name) {
        String os = name.toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) return WINDOWS;
        if (os.startsWith("mac") || os.equals("darwin")) return MAC;
        if (os.startsWith("linux")) return LINUX;
        throw new IllegalStateException("Unsupported operating system: " + name);
    }
}
