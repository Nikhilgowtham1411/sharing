import com.nikhilgowtham.linkshare.ShareServer;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** End-to-end test of the server over a real socket. Run with "serve" to keep it open for manual testing. */
public class ShareServerTest {
    static final Map<String, byte[]> saved = new HashMap<>();
    static final List<String> texts = new ArrayList<>();
    static byte[] big = new byte[20 * 1024 * 1024];
    static int port;

    public static void main(String[] args) throws Exception {
        new Random(1).nextBytes(big);
        ShareServer.Host host = new ShareServer.Host() {
            public byte[] page() throws IOException { return Files.readAllBytes(Paths.get("android/app/src/main/assets/index.html")); }
            public List<ShareServer.Item> items() { return List.of(new ShareServer.Item("a", "my video \"1\".mp4", big.length)); }
            public InputStream open(String id) { return new ByteArrayInputStream(big); }
            public ShareServer.Sink create(String name) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                return new ShareServer.Sink() {
                    public OutputStream stream() { return out; }
                    public void commit() { synchronized (saved) { saved.put(name, out.toByteArray()); } }
                    public void abort() { synchronized (saved) { saved.put("aborted:" + name, new byte[0]); } }
                };
            }
            public String text() { return "hello\nfrom phone"; }
            public void received(String text) { texts.add(text); }
        };
        ShareServer server = new ShareServer(host, "1234");
        port = server.start(args.length > 0 ? 8765 : 0);
        if (args.length > 0) {
            while (true) {
                Thread.sleep(1000);
                synchronized (saved) { saved.forEach((k, v) -> System.out.println("saved " + k + " " + v.length)); saved.clear(); }
                if (!texts.isEmpty()) { System.out.println("text " + texts); texts.clear(); }
            }
        }

        check(call("GET", "/", null, null).getResponseCode() == 200, "page");
        check(call("GET", "/api/list", null, null).getResponseCode() == 401, "no code");
        String list = new String(call("GET", "/api/list", "1234", null).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        check(list.contains("hello\\u000afrom phone") && list.contains("my video \\\"1\\\".mp4"), "list " + list);

        long start = System.nanoTime();
        byte[] down = call("GET", "/api/file/a?c=1234", null, null).getInputStream().readAllBytes();
        System.out.printf("download 20 MB: %.0f ms%n", (System.nanoTime() - start) / 1e6);
        check(Arrays.equals(down, big), "download bytes");

        HttpURLConnection part = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/api/file/a?c=1234").openConnection();
        part.setRequestProperty("Range", "bytes=1000-");
        check(part.getResponseCode() == 206, "resume status");
        check(Arrays.equals(part.getInputStream().readAllBytes(), Arrays.copyOfRange(big, 1000, big.length)), "resume bytes");

        check(call("POST", "/api/upload?name=..%2F..%2Fphoto%20%E0%B0%85.jpg", "1234", big).getResponseCode() == 200, "upload");
        check(Arrays.equals(saved.get("_.._photo \u0c05.jpg"), big), "upload bytes and safe name " + saved.keySet());
        check(call("POST", "/api/upload?name=x", "0000", new byte[10]).getResponseCode() == 401, "upload without code");
        check(!saved.containsKey("x"), "nothing saved without code");

        try (Socket s = new Socket("127.0.0.1", port)) {
            s.getOutputStream().write("POST /api/upload?name=cut HTTP/1.1\r\nX-Code: 1234\r\nContent-Length: 100\r\n\r\nabc".getBytes());
            s.shutdownOutput();
            s.getInputStream().readAllBytes();
        }
        check(saved.containsKey("aborted:cut") && !saved.containsKey("cut"), "cancelled upload removed");

        check(call("POST", "/api/text", "1234", "link".getBytes()).getResponseCode() == 200, "text");
        check(texts.equals(List.of("link")), "text received");

        for (int i = 0; i < 10; i++) call("GET", "/api/list", "9999", null).getResponseCode();
        check(call("GET", "/api/list", "1234", null).getResponseCode() == 429, "lockout after wrong codes");
        server.stop();
        System.out.println("ALL PASSED");
    }

    static HttpURLConnection call(String method, String path, String code, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection(Proxy.NO_PROXY);
        c.setRequestMethod(method);
        if (code != null) c.setRequestProperty("X-Code", code);
        if (body != null) {
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
        }
        return c;
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok " + what.split(" \\{")[0]);
    }
}
