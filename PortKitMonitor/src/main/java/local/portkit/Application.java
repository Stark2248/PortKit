package local.portkit;

import local.portkit.launcher.MonitorLauncher;
import local.portkit.launcher.UninstallLauncher;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class Application {
    public static void main(String[] args) throws Exception {
        if(args.length==3 && "--activate".equals(args[0])) {
            MonitorLauncher.activate(args[1],Long.parseLong(args[2]));
            return;
        }
        if(args.length == 1 && "--uninstall".equals(args[0])) {
            System.exit(UninstallLauncher.run() ? 0 : 1);
            return;
        }
        if(args.length>0 && "--launch".equals(args[0])) {
            MonitorLauncher.launch(!java.util.Arrays.asList(args).contains("--no-browser"));
            return;
        }
        SpringApplication.run(Application.class, args);
    }
}
