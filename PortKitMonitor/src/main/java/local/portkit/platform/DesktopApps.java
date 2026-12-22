package local.portkit.platform;

import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Only fixed application names are accepted. Never search the project directory. */
public record DesktopApps(HostPlatform host, Path home, Map<String,String> env) {
    public static DesktopApps current() {
        return new DesktopApps(HostPlatform.current(), Path.of(System.getProperty("user.home")), System.getenv());
    }

    public Path windowsPgAdmin() {
        return Path.of(env.getOrDefault("ProgramFiles","C:/Program Files"),"pgAdmin 4");
    }

    public Optional<Path> find(String id) {
        var paths = new ArrayList<Path>();
        String sqlHome = env.get("SQLDEVELOPER_HOME");
        if ("sqldeveloper".equals(id) && sqlHome != null && !sqlHome.isBlank()) {
            Path root = Path.of(sqlHome);
            if (root.isAbsolute()) {
                if (host == HostPlatform.MAC && sqlHome.endsWith(".app")) paths.add(root);
                else paths.add(root.resolve(host == HostPlatform.WINDOWS ? "sqldeveloper.exe" : "sqldeveloper.sh"));
            }
        }
        switch (host) {
            case WINDOWS -> {
                Path programs = windowsPgAdmin().getParent();
                Path local = Path.of(env.getOrDefault("LOCALAPPDATA",programs.toString()));
                var names = switch(id) {
                    case "pgadmin" -> List.of("pgAdmin 4/runtime/pgAdmin4.exe");
                    case "sqldeveloper" -> List.of("sqldeveloper/sqldeveloper.exe","Oracle/sqldeveloper/sqldeveloper.exe");
                    case "dbeaver" -> List.of("DBeaver/dbeaver.exe");
                    case "dbvis" -> List.of("DbVisualizer/dbvis.exe");
                    default -> List.<String>of();
                };
                for (Path base : List.of(programs,local.resolve("Programs"),local,home,Path.of("C:/")))
                    for (String name : names) paths.add(base.resolve(name));
            }
            case MAC -> {
                var bundles = switch(id) {
                    case "pgadmin" -> List.of("pgAdmin 4.app","pgAdmin 4/pgAdmin 4.app");
                    case "sqldeveloper" -> List.of("SQLDeveloper.app","SQL Developer.app","Oracle SQL Developer.app");
                    case "dbeaver" -> List.of("DBeaver.app/Contents/MacOS/dbeaver","DBeaver Community.app/Contents/MacOS/dbeaver");
                    case "dbvis" -> List.of("DbVisualizer.app","DbVisualizer/DbVisualizer.app");
                    default -> List.<String>of();
                };
                for (Path base : List.of(home.resolve("Applications"),Path.of("/Applications")))
                    for (String bundle : bundles) paths.add(base.resolve(bundle));
            }
            case LINUX -> {
                switch(id) {
                    case "pgadmin" -> paths.add(Path.of("/usr/pgadmin4/bin/pgadmin4"));
                    case "sqldeveloper" -> {
                        paths.add(home.resolve("sqldeveloper/sqldeveloper.sh"));
                        paths.add(Path.of("/opt/sqldeveloper/sqldeveloper.sh"));
                        paths.add(Path.of("/opt/oracle-sqldeveloper/sqldeveloper.sh"));
                    }
                    case "dbvis" -> paths.add(Path.of("/opt/DbVisualizer/dbvis"));
                    case "dbeaver" -> paths.add(Path.of("/usr/share/dbeaver/dbeaver"));
                }
            }
        }
        if (host != HostPlatform.WINDOWS) {
            var binaries = switch(id) {
                case "pgadmin" -> List.of("pgadmin4");
                case "sqldeveloper" -> List.of("sqldeveloper","sqldeveloper.sh");
                case "dbeaver" -> List.of("dbeaver","dbeaver-ce");
                case "dbvis" -> List.of("dbvis");
                default -> List.<String>of();
            };
            for (String dir : env.getOrDefault("PATH","").split(Pattern.quote(File.pathSeparator))) {
                Path base = Path.of(dir);
                if (base.isAbsolute()) for (String name : binaries) paths.add(base.resolve(name));
            }
        }
        return paths.stream().filter(p -> host == HostPlatform.MAC && p.toString().endsWith(".app")
            ? Files.isRegularFile(p.resolve("Contents/Info.plist"))
            : Files.isRegularFile(p) && (host == HostPlatform.WINDOWS || Files.isExecutable(p))).findFirst();
    }

    public List<String> command(Path target, String... args) {
        var command = new ArrayList<String>();
        if (host == HostPlatform.MAC && target.toString().endsWith(".app")) {
            command.addAll(List.of("/usr/bin/open","-a",target.toString()));
            if (args.length > 0) command.add("--args");
        } else command.add(target.toString());
        command.addAll(List.of(args));
        return command;
    }
}
