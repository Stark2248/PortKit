package local.portkit.launcher;

import local.portkit.platform.HostPlatform;
import local.portkit.service.UninstallService;
import java.io.*;
import javax.swing.*;

public final class UninstallLauncher {
    private static final String TITLE = "Uninstall PortKit";
    private static final String OPTIONS = """
        Uninstall the monitor, CLI and bundled Java?
        Keep leaves running and stopped servers and all their data intact.
        Delete reviews local PortKit servers and data across ALL projects.
        Project files, exported kits and Docker images are always kept.""";

    public static boolean run() {
        boolean windows = HostPlatform.current() == HostPlatform.WINDOWS;
        try {
            if (MonitorLauncher.ready()) {
                message(windows,"Exit PortKit Monitor from the dashboard, then run the uninstaller again.");
                return false;
            }
            var input = new BufferedReader(new InputStreamReader(System.in));
            var service = new UninstallService();
            if (!windows) return console(input,service);
            Object[] buttons = {"Keep servers and data", "Review deletion...", "Cancel"};
            int answer = JOptionPane.showOptionDialog(null,OPTIONS,TITLE,JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE,null,buttons,buttons[0]);
            if (answer != 1) return answer == 0;
            return review(service, true, input);
        } catch (Exception e) {
            message(windows,"Uninstall stopped. "+e.getMessage()+
                "\nCheck Docker before retrying. Any completed deletions cannot be undone.");
            return false;
        }
    }

    private static void message(boolean windows, String text) {
        if (windows) JOptionPane.showMessageDialog(null,text,TITLE,JOptionPane.WARNING_MESSAGE);
        else System.err.println(text);
    }

    static boolean console(BufferedReader input, UninstallService service) throws IOException {
        System.out.println(OPTIONS);
        System.out.print("[K]eep and uninstall / [D]elete and uninstall / [C]ancel (default K): ");
        System.out.flush();
        String line = input.readLine();
        if (line == null) return false;
        return switch (line.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "", "k", "keep" -> true;
            case "d", "delete" -> review(service,false,input);
            default -> false;
        };
    }

    private static boolean review(UninstallService service, boolean windows, BufferedReader input) throws IOException {
        var targets = service.preview();
        if (targets.isEmpty()) {
            message(windows,"No verified PortKit servers or volumes found. Uninstalling the app only.");
            return true;
        }
        StringBuilder text = new StringBuilder("Permanently delete these servers and volumes?\n\n");
        for (var t : targets) text.append(t.description()).append("  ").append(t.volume()).append('\n');
        String phrase = "DELETE "+targets.size();
        text.append("\nUnverified detached volumes are kept. This cannot be undone.\n")
            .append("Type ").append(phrase).append(" to delete, or cancel to leave everything intact.");
        String answer;
        if (windows) {
            JTextArea list = new JTextArea(text.toString(), Math.min(targets.size()+6,16), 74);
            list.setEditable(false);
            list.setCaretPosition(0);
            answer = JOptionPane.showInputDialog(null,new JScrollPane(list),TITLE,JOptionPane.WARNING_MESSAGE);
        } else {
            System.out.println(text);
            answer = input.readLine();
        }
        if (!phrase.equals(answer)) return false;
        service.delete(targets);
        return true;
    }
}
