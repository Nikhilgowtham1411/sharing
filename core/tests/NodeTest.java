import com.nikhilgowtham.linkshare.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Runs a "PC" and a "phone" node and moves files between them. "serve" keeps them open for UI testing. */
public class NodeTest {
    static Path base;

    static Node node(String name) throws Exception {
        Path root = Files.createDirectories(base.resolve(name));
        LocalSide local = new LocalSide(Map.of(name + " storage", root.toFile()), root.resolve("inbox").toFile(), f -> { });
        Node node = new Node(name, local, Files.readAllBytes(Paths.get("core/web/index.html")), base.resolve(name + ".properties"));
        node.start(0, false);
        return node;
    }

    public static void main(String[] args) throws Exception {
        base = Files.createTempDirectory("linkshare").toRealPath();
        Node pc = node("pc"), phone = node("phone");
        byte[] big = new byte[30 * 1024 * 1024];
        new Random(1).nextBytes(big);
        Path album = Files.createDirectories(base.resolve("pc/album/inner"));
        Files.write(album.resolve("clip \u0c05 & 1.mp4"), big);
        Files.createDirectories(base.resolve("pc/album/empty"));
        Files.write(base.resolve("phone/note.txt"), "from phone".getBytes());

        if (args.length > 0) {
            System.out.println(pc.uiUrl() + "\n" + phone.uiUrl() + "\n127.0.0.1:" + phone.port() + " " + phone.code + "\n" + base);
            Thread.sleep(600_000);
            return;
        }

        fails(() -> pc.connect("127.0.0.1:" + phone.port(), "000000x"), "wrong code rejected");
        for (String bad : new String[] {"", ":8765", "abc def:x", "127.0.0.1:" + pc.port()}) {
            try {
                pc.connect(bad, phone.code);
                throw new AssertionError("accepted " + bad);
            } catch (IOException expected) {
                System.out.println("ok \"" + bad + "\" -> " + expected.getMessage());
            }
        }
        pc.connect("127.0.0.1." + phone.port(), phone.code); // dot typed instead of colon
        check(phone.connectedSide() != null, "other device connects back by itself");

        long start = System.nanoTime();
        String res = ui(pc, "transfer", "from=local&dest=" + enc(base.resolve("phone").toString()) + "&p=" + enc(base.resolve("pc/album").toString()));
        await(pc);
        System.out.printf("30 MB folder push: %.0f ms%n", (System.nanoTime() - start) / 1e6);
        check(Arrays.equals(Files.readAllBytes(base.resolve("phone/album/inner/clip \u0c05 & 1.mp4")), big), "folder pushed intact");
        check(Files.isDirectory(base.resolve("phone/album/empty")), "empty folder kept");

        ui(phone, "transfer", "from=remote&dest=&p=" + enc(base.resolve("pc/album").toString()));
        await(phone);
        check(Files.exists(base.resolve("phone/inbox/album/inner/clip \u0c05 & 1.mp4")), "phone pulls from PC into inbox");

        ui(phone, "transfer", "from=local&dest=" + enc(base.resolve("pc").toString()) + "&p=" + enc(base.resolve("phone/note.txt").toString()));
        ui(phone, "transfer", "from=local&dest=" + enc(base.resolve("pc").toString()) + "&p=" + enc(base.resolve("phone/note.txt").toString()));
        await(phone);
        check(Files.exists(base.resolve("pc/note.txt")) && Files.exists(base.resolve("pc/note (1).txt")), "nothing is overwritten");

        Side remote = pc.connectedSide();
        Files.createDirectories(base.resolve("phone/.linkshare"));
        fails(() -> remote.list(base.resolve("phone/.linkshare").toString()), "app settings folder is private");
        fails(() -> remote.list(base.toString()), "cannot list outside shared folders");
        fails(() -> remote.read(base.resolve("phone/../pc.properties").toString()), "cannot read with ..");
        fails(() -> remote.write(base.toString(), "x", new ByteArrayInputStream(new byte[1]), 1), "cannot write outside");
        remote.write("", "../../evil.sh", new ByteArrayInputStream(new byte[1]), 1);
        check(Files.exists(base.resolve("phone/inbox/_.._evil.sh")), "file names are cleaned");
        fails(() -> remote.write("", "short", new ByteArrayInputStream(new byte[1]), 5), "cut transfer fails");
        Thread.sleep(300);
        try (var files = Files.list(base.resolve("phone/inbox"))) {
            check(files.noneMatch(p -> p.getFileName().toString().contains("short") || p.toString().endsWith(".part")), "no partial files left");
        }

        HttpURLConnection noToken = (HttpURLConnection) new URL("http://127.0.0.1:" + pc.port() + "/ui/state").openConnection(Proxy.NO_PROXY);
        check(noToken.getResponseCode() == 404, "UI API needs the token");
        pc.stop();
        phone.stop();
        System.out.println("ALL PASSED");
    }

    static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    static String ui(Node n, String path, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + n.port() + "/ui/" + path).openConnection(Proxy.NO_PROXY);
        c.setRequestProperty("X-Token", n.token);
        if (body != null) {
            c.setDoOutput(true);
            c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        }
        return new String(c.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    static void await(Node n) throws Exception {
        for (int i = 0; i < 300; i++) {
            String state = ui(n, "state", null);
            check(!state.contains("Failed"), null);
            if (!state.matches("(?s).*\"status\":\"(Waiting|Counting|Sending)\".*")) return;
            Thread.sleep(100);
        }
        throw new AssertionError("transfer timed out");
    }

    interface Action { void run() throws Exception; }

    static void fails(Action action, String what) {
        try { action.run(); }
        catch (Exception expected) { System.out.println("ok " + what); return; }
        throw new AssertionError(what);
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what == null ? "transfer failed" : what);
        if (what != null) System.out.println("ok " + what);
    }
}
