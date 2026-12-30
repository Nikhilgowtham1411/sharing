import com.nikhilgowtham.linkshare.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.InetAddress;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** The PC app: starts the node and shows its file manager in an app window. */
public final class Main {
    private static FileLock lock; // held while the app runs

    public static void main(String[] args) throws Exception {
        Path home = Paths.get(System.getProperty("user.home"));
        Path data = home.resolve(".linkshare");
        Files.createDirectories(data);
        // Earlier versions let Edge sign in and sync into this folder; remove that profile.
        delete(data.resolve("window").toFile());
        Path urlFile = data.resolve("url");
        lock = FileChannel.open(data.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock();
        if (lock == null) { // already running: just show its window
            window(new String(Files.readAllBytes(urlFile), StandardCharsets.UTF_8), data);
            return;
        }

        Map<String, File> roots = new LinkedHashMap<>();
        for (String folder : new String[] {"Downloads", "Desktop", "Documents", "Pictures", "Videos", "Music"}) {
            File f = home.resolve(folder).toFile();
            if (f.isDirectory()) roots.put(folder, f);
        }
        roots.put("Home", home.toFile());
        for (File drive : File.listRoots()) roots.put("Drive " + drive.getPath(), drive);
        LocalSide local = new LocalSide(roots, home.resolve("Downloads").resolve("LinkShare").toFile(), f -> { });

        byte[] page;
        try (InputStream in = Main.class.getResourceAsStream("/index.html");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
            page = out.toByteArray();
        }
        String name;
        try { name = InetAddress.getLocalHost().getHostName(); }
        catch (IOException unknown) { name = "PC"; }
        Node node = new Node(name, local, page, data.resolve("config.properties"));
        node.start(8765, true);
        node.onQuit(() -> System.exit(0));
        Files.write(urlFile, node.uiUrl().getBytes(StandardCharsets.UTF_8));

        long opened = System.currentTimeMillis();
        Process app = window(node.uiUrl(), data);
        if (app != null) {
            app.waitFor();
            // Closing the window closes the app. A quick exit means the browser handed off, so stay running.
            if (System.currentTimeMillis() - opened > 5000) System.exit(0);
        }
        tray(node.uiUrl(), data);
        Thread.currentThread().join();
    }

    private static void delete(File file) {
        if (Files.isSymbolicLink(file.toPath())) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }

    private static Process window(String url, Path data) throws Exception {
        for (String env : new String[] {"ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA"}) {
            String base = System.getenv(env);
            if (base == null) continue;
            for (String exe : new String[] {"Microsoft\\Edge\\Application\\msedge.exe", "Google\\Chrome\\Application\\chrome.exe"}) {
                File browser = new File(base, exe);
                if (!browser.isFile()) continue;
                return new ProcessBuilder(browser.getPath(), "--app=" + url, "--user-data-dir=" + data.resolve("app-window"),
                    "--disable-sync", "--disable-features=msImplicitSignin",
                    "--no-first-run", "--no-default-browser-check", "--disable-background-mode", "--window-size=1100,750").start();
            }
        }
        if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(new URI(url));
        else System.out.println("Open " + url);
        return null;
    }

    private static void tray(String url, Path data) throws Exception {
        if (!SystemTray.isSupported()) return;
        BufferedImage icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = icon.createGraphics();
        g.setColor(new Color(0x8D4CFF));
        g.fillOval(0, 0, 16, 16);
        g.dispose();
        PopupMenu menu = new PopupMenu();
        MenuItem open = new MenuItem("Open LinkShare"), quit = new MenuItem("Quit");
        open.addActionListener(e -> {
            try { window(url, data); } catch (Exception failed) { failed.printStackTrace(); }
        });
        quit.addActionListener(e -> System.exit(0));
        menu.add(open);
        menu.add(quit);
        SystemTray.getSystemTray().add(new TrayIcon(icon, "LinkShare", menu));
    }
}
