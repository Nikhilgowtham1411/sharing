package com.nikhilgowtham.linkshare;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/**
 * The part shared by the PC and phone apps: an HTTP server with a peer API (other device, needs the code)
 * and a UI API (this device only, needs the token), plus the transfer queue and discovery.
 */
public final class Node {
    private static final int BEACON_PORT = 8766;

    public static final class Job {
        final String name;
        volatile long total, done;
        volatile String status = "Waiting";
        volatile boolean cancelled;
        Job(String name) { this.name = name; }
    }

    public final String name, code, token;
    private final LocalSide local;
    private final byte[] page;
    private final Path config;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final ExecutorService transfers = Executors.newSingleThreadExecutor();
    private final List<Job> jobs = new CopyOnWriteArrayList<>();
    private final Map<String, String[]> found = new ConcurrentHashMap<>(); // address -> {name, time}
    private ServerSocket server;
    private DatagramSocket beacon;
    private volatile RemoteSide peer;
    private volatile String peerName = "", receivedText = "";
    private volatile boolean connected, running = true;
    private volatile Runnable quit;
    private int wrongCodes;

    public Node(String name, LocalSide local, byte[] page, Path config) throws IOException {
        this.name = name; this.local = local; this.page = page; this.config = config;
        Properties saved = load();
        String savedCode = saved.getProperty("code", "");
        SecureRandom random = new SecureRandom();
        code = savedCode.length() == 6 ? savedCode : String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        token = Long.toHexString(random.nextLong()) + Long.toHexString(random.nextLong());
        if (saved.containsKey("peer")) {
            peer = new RemoteSide(saved.getProperty("peer"), saved.getProperty("peerCode", ""));
            peerName = saved.getProperty("peerName", "");
        }
        save();
    }

    public Side connectedSide() { return connected ? peer : null; }

    public void onQuit(Runnable action) { quit = action; }

    public int port() { return server.getLocalPort(); }

    public String uiUrl() { return "http://127.0.0.1:" + port() + "/?t=" + token; }

    public void start(int preferredPort, boolean discovery) throws IOException {
        try { server = new ServerSocket(preferredPort); }
        catch (BindException busy) { server = new ServerSocket(0); }
        daemon(() -> {
            while (running) {
                try {
                    Socket socket = server.accept();
                    pool.execute(() -> serve(socket));
                } catch (IOException | RejectedExecutionException stopped) { return; }
            }
        });
        daemon(this::keepConnected);
        if (discovery) startDiscovery();
    }

    public void stop() {
        running = false;
        try { server.close(); } catch (IOException ignored) { }
        if (beacon != null) beacon.close();
        transfers.shutdownNow();
        pool.shutdownNow();
    }

    private static void daemon(Runnable task) {
        Thread thread = new Thread(task);
        thread.setDaemon(true);
        thread.start();
    }

    // ---- connection -------------------------------------------------------

    private Properties load() {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(config)) { p.load(in); } catch (IOException first) { }
        return p;
    }

    private synchronized void save() {
        Properties p = new Properties();
        p.setProperty("code", code);
        RemoteSide current = peer;
        if (current != null) {
            p.setProperty("peer", current.address);
            p.setProperty("peerCode", current.code);
            p.setProperty("peerName", peerName);
        }
        try (OutputStream out = Files.newOutputStream(config)) { p.store(out, "LinkShare"); } catch (IOException ignored) { }
    }

    /** Connects to the other device and asks it to connect back, so both show both file managers. */
    public void connect(String address, String theirCode) throws IOException {
        address = target(address);
        theirCode = theirCode.trim();
        if (!theirCode.matches("\\d{6}")) throw new IOException("Type the 6-digit code shown on the other device");
        RemoteSide next = new RemoteSide(address, theirCode);
        try {
            HttpURLConnection c = next.open("POST", "/peer/hello?port=" + port() + "&name=" + encode(name));
            c.setRequestProperty("X-My-Code", code);
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(0);
            c.getOutputStream().close();
            try (InputStream in = RemoteSide.check(c)) { peerName = new String(readAll(in), StandardCharsets.UTF_8); }
        } catch (ConnectException | NoRouteToHostException | SocketTimeoutException | UnknownHostException unreachable) {
            throw new IOException("Cannot reach " + address + ". Use the same Wi-Fi, keep LinkShare open there, "
                + "and allow it in Windows Firewall.");
        }
        peer = next;
        connected = true;
        save();
    }

    /** Turns what was typed into host:port, forgiving "192.168.1.5.8765" and "192.168.1.5 8765". */
    private String target(String typed) throws IOException {
        String address = typed.trim().replaceFirst("^https?://", "").replaceAll("/.*$", "");
        if (address.isEmpty()) {
            List<String> nearby = new ArrayList<>();
            long old = System.currentTimeMillis() - 8000;
            found.forEach((key, value) -> { if (Long.parseLong(value[1]) >= old) nearby.add(key); });
            if (nearby.size() != 1) throw new IOException("Tap the other device in the list, or type its address");
            address = nearby.get(0);
        }
        address = address.replaceFirst("^(\\d+\\.\\d+\\.\\d+\\.\\d+)[\\s.,;]+(\\d+)$", "$1:$2").replace(',', '.');
        if (!address.contains(":")) address += ":8765";
        if (!address.matches("[A-Za-z0-9.-]+:\\d{1,5}")) throw new IOException("Address should look like 192.168.1.5:8765");
        String host = address.substring(0, address.indexOf(':'));
        int port = Integer.parseInt(address.substring(address.indexOf(':') + 1));
        if (port == port() && (host.startsWith("127.") || host.equals("localhost") || addresses().contains(host))) {
            throw new IOException("That is this device's own address. Enter the other device's address.");
        }
        return address;
    }

    private void keepConnected() {
        while (running) {
            RemoteSide current = peer;
            if (current != null) {
                try {
                    current.list("");
                    // Say hello again if either app restarted, so the other side reconnects too.
                    if (!connected) connect(current.address, current.code);
                } catch (IOException | RuntimeException away) {
                    if (peer == current) connected = false;
                }
            }
            try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
        }
    }

    public static List<String> addresses() {
        List<String> first = new ArrayList<>(), others = new ArrayList<>();
        try {
            for (NetworkInterface card : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String n = (card.getName() + " " + card.getDisplayName()).toLowerCase(Locale.ROOT);
                if (!card.isUp() || card.isLoopback() || n.startsWith("rmnet") || n.startsWith("tun") || n.startsWith("ccmni")) continue;
                for (InetAddress ip : Collections.list(card.getInetAddresses())) {
                    if (!(ip instanceof Inet4Address) || !ip.isSiteLocalAddress()) continue;
                    boolean virtual = n.contains("virtual") || n.contains("vmware") || n.contains("hyper-v");
                    (virtual ? others : first).add(ip.getHostAddress());
                }
            }
        } catch (SocketException ignored) { }
        first.addAll(others);
        return first;
    }

    private void startDiscovery() {
        try {
            beacon = new DatagramSocket(null);
            beacon.setReuseAddress(true);
            beacon.setBroadcast(true);
            beacon.bind(new InetSocketAddress(BEACON_PORT));
        } catch (IOException unavailable) { return; } // typing the address still works
        daemon(() -> {
            byte[] buffer = new byte[512];
            while (running) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    beacon.receive(packet);
                    String[] f = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8).split("\t");
                    String from = packet.getAddress().getHostAddress();
                    if (f.length == 3 && f[0].equals("LINKSHARE1") && !addresses().contains(from)) {
                        found.put(from + ":" + Integer.parseInt(f[2]), new String[] {f[1], Long.toString(System.currentTimeMillis())});
                    }
                } catch (IOException | RuntimeException e) { if (!running) return; }
            }
        });
        daemon(() -> {
            while (running) {
                byte[] hello = ("LINKSHARE1\t" + name.replace('\t', ' ') + "\t" + port()).getBytes(StandardCharsets.UTF_8);
                try {
                    for (NetworkInterface card : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                        if (!card.isUp() || card.isLoopback()) continue;
                        for (InterfaceAddress a : card.getInterfaceAddresses()) {
                            if (a.getBroadcast() == null) continue;
                            try { beacon.send(new DatagramPacket(hello, hello.length, a.getBroadcast(), BEACON_PORT)); }
                            catch (IOException blocked) { }
                        }
                    }
                    Thread.sleep(2000);
                } catch (SocketException e) { return; }
                catch (InterruptedException e) { return; }
            }
        });
    }

    // ---- transfers --------------------------------------------------------

    private Side side(String which) throws IOException {
        if (which.equals("local")) return local;
        RemoteSide current = peer;
        if (current == null) throw new IOException("Not connected");
        return current;
    }

    /** Queues a copy of files and folders from one side to the other. */
    public void transfer(Side from, Side to, List<String> paths, String dest, String label) {
        Job job = new Job(label);
        jobs.add(0, job);
        while (jobs.size() > 30) jobs.remove(jobs.size() - 1);
        transfers.execute(() -> {
            try {
                job.status = "Counting";
                List<Side.Entry> items = new ArrayList<>();
                for (String path : paths) items.add(entry(from, path));
                for (Side.Entry item : items) job.total += total(from, item, job, 0);
                job.status = "Sending";
                for (Side.Entry item : items) copy(from, to, item, dest, job, 0);
                job.status = "Done";
            } catch (IOException | RuntimeException failed) {
                job.status = job.cancelled ? "Cancelled" : "Failed: " + failed.getMessage();
            }
        });
    }

    /** Looks a path up in its parent's listing, to get its name, size and type. */
    private static Side.Entry entry(Side side, String path) throws IOException {
        int cut = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        String parent = path.substring(0, Math.max(cut, 0));
        if (parent.isEmpty() || parent.endsWith(":")) parent += path.charAt(cut);
        for (Side.Entry e : side.list(parent).entries) if (e.path.equals(path)) return e;
        throw new IOException("File no longer exists");
    }

    private static void guard(Job job, int depth) throws IOException {
        if (job.cancelled || Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
        if (depth > 40) throw new IOException("Folders are nested too deeply");
    }

    private static long total(Side from, Side.Entry item, Job job, int depth) throws IOException {
        guard(job, depth);
        if (!item.dir) return item.size;
        long sum = 0;
        for (Side.Entry child : from.list(item.path).entries) sum += total(from, child, job, depth + 1);
        return sum;
    }

    private static void copy(Side from, Side to, Side.Entry item, String dest, Job job, int depth) throws IOException {
        guard(job, depth);
        if (item.dir) {
            // List first, so copying a folder into itself cannot recurse forever.
            List<Side.Entry> children = from.list(item.path).entries;
            String made = to.mkdir(dest, item.name);
            for (Side.Entry child : children) copy(from, to, child, made, job, depth + 1);
            return;
        }
        try (InputStream in = counted(from.read(item.path), job)) {
            to.write(dest, item.name, in, item.size);
        }
    }

    private static InputStream counted(InputStream in, Job job) {
        return new FilterInputStream(in) {
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (job.cancelled) throw new IOException("Cancelled");
                int n = super.read(b, off, len);
                if (n > 0) job.done += n;
                return n;
            }
        };
    }

    // ---- HTTP -------------------------------------------------------------

    private void serve(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(30_000);
            InputStream in = new BufferedInputStream(s.getInputStream(), 256 * 1024);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 256 * 1024);
            String request = line(in);
            if (request == null) return;
            String[] parts = request.split(" ");
            if (parts.length < 2) return;
            Map<String, String> headers = new HashMap<>();
            for (int i = 0; i < 100; i++) {
                String header = line(in);
                if (header == null || header.isEmpty()) break;
                int colon = header.indexOf(':');
                if (colon > 0) headers.put(header.substring(0, colon).trim().toLowerCase(Locale.ROOT), header.substring(colon + 1).trim());
            }
            try {
                route(parts[0], parts[1], headers, s.getInetAddress(), in, out);
            } catch (IOException | RuntimeException failed) {
                reply(out, "400 Bad Request", "text/plain", bytes(String.valueOf(failed.getMessage())));
            }
            out.flush();
        } catch (IOException ignored) {
            // The other end went away.
        }
    }

    private void route(String method, String target, Map<String, String> headers, InetAddress from,
                       InputStream in, OutputStream out) throws IOException {
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        Map<String, List<String>> query = new HashMap<>();
        if (q >= 0) parse(target.substring(q + 1), query);
        long length = Long.parseLong(headers.getOrDefault("content-length", "0"));

        if (method.equals("GET") && path.equals("/")) {
            reply(out, "200 OK", "text/html; charset=utf-8", page);
        } else if (path.startsWith("/peer/")) {
            String denied = check(headers.get("x-code"));
            if (denied != null) reply(out, denied, "text/plain", bytes(denied));
            else peerApi(method + " " + path.substring(6), query, headers, from, in, length, out);
        } else if (path.startsWith("/ui/") && from.isLoopbackAddress() && token.equals(headers.get("x-token"))) {
            uiApi(method + " " + path.substring(4), query, in, length, out);
        } else {
            reply(out, "404 Not Found", "text/plain", bytes("Not found"));
        }
    }

    private synchronized String check(String given) {
        if (wrongCodes >= 10) return "429 Too Many Requests";
        if (code.equals(given)) return null;
        if (given != null && !given.isEmpty()) wrongCodes++;
        return "401 Unauthorized";
    }

    private void peerApi(String call, Map<String, List<String>> query, Map<String, String> headers, InetAddress from,
                         InputStream in, long length, OutputStream out) throws IOException {
        switch (call) {
            case "GET list": {
                Side.Listing l = local.list(one(query, "path"));
                StringBuilder s = new StringBuilder("P\t").append(encode(l.path)).append('\t')
                    .append(l.parent == null ? "-" : encode(l.parent));
                for (Side.Entry e : l.entries) {
                    s.append('\n').append(e.dir ? 'D' : 'F').append('\t').append(e.size).append('\t')
                        .append(encode(e.name)).append('\t').append(encode(e.path));
                }
                reply(out, "200 OK", "text/plain; charset=utf-8", bytes(s.toString()));
                break;
            }
            case "GET read": {
                String file = one(query, "path");
                long size = local.size(file);
                try (InputStream data = local.read(file)) {
                    out.write(bytes("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: " + size
                        + "\r\nConnection: close\r\n\r\n"));
                    byte[] buffer = new byte[256 * 1024];
                    for (int n; (n = data.read(buffer)) != -1; ) out.write(buffer, 0, n);
                }
                break;
            }
            case "POST mkdir":
                ok(out, local.mkdir(one(query, "dir"), one(query, "name")));
                break;
            case "POST write":
                local.write(one(query, "dir"), one(query, "name"), in, length);
                ok(out, "OK");
                break;
            case "POST text":
                receivedText = new String(body(in, length), StandardCharsets.UTF_8);
                ok(out, "OK");
                break;
            case "POST hello": {
                String address = from.getHostAddress() + ":" + Integer.parseInt(one(query, "port"));
                RemoteSide current = peer;
                peerName = one(query, "name");
                if (current == null || !current.address.equals(address) || !current.code.equals(headers.get("x-my-code"))) {
                    peer = new RemoteSide(address, headers.getOrDefault("x-my-code", ""));
                    save();
                }
                connected = true;
                ok(out, name);
                break;
            }
            default:
                reply(out, "404 Not Found", "text/plain", bytes("Not found"));
        }
    }

    private void uiApi(String call, Map<String, List<String>> query, InputStream in, long length, OutputStream out) throws IOException {
        if (call.equals("POST drop")) { // a file dragged in from outside the app
            side(one(query, "side")).write(one(query, "dest"), one(query, "name"), in, length);
            ok(out, "OK");
            return;
        }
        if (call.startsWith("POST ") && length > 0) parse(new String(body(in, length), StandardCharsets.UTF_8), query);
        switch (call) {
            case "GET state":
                reply(out, "200 OK", "application/json; charset=utf-8", bytes(state()));
                return;
            case "GET list": {
                Side.Listing l = side(one(query, "side")).list(one(query, "path"));
                StringBuilder s = new StringBuilder("{\"path\":").append(quote(l.path)).append(",\"parent\":")
                    .append(l.parent == null ? "null" : quote(l.parent)).append(",\"entries\":[");
                for (int i = 0; i < l.entries.size(); i++) {
                    Side.Entry e = l.entries.get(i);
                    if (i > 0) s.append(',');
                    s.append("{\"dir\":").append(e.dir).append(",\"size\":").append(e.size)
                        .append(",\"name\":").append(quote(e.name)).append(",\"path\":").append(quote(e.path)).append('}');
                }
                reply(out, "200 OK", "application/json; charset=utf-8", bytes(s.append("]}").toString()));
                return;
            }
            case "POST connect":
                connect(one(query, "address"), one(query, "code"));
                break;
            case "POST disconnect":
                peer = null;
                connected = false;
                peerName = "";
                save();
                break;
            case "POST transfer": {
                String fromSide = one(query, "from");
                List<String> paths = query.getOrDefault("p", Collections.emptyList());
                if (paths.isEmpty()) break;
                String first = paths.get(0);
                String label = first.substring(Math.max(first.lastIndexOf('/'), first.lastIndexOf('\\')) + 1)
                    + (paths.size() > 1 ? " + " + (paths.size() - 1) + " more" : "");
                transfer(side(fromSide), side(fromSide.equals("local") ? "remote" : "local"), paths, one(query, "dest"), label);
                break;
            }
            case "POST mkdir":
                side(one(query, "side")).mkdir(one(query, "dir"), one(query, "name"));
                break;
            case "POST cancel":
                for (Job job : jobs) job.cancelled = true;
                break;
            case "POST text": {
                RemoteSide current = peer;
                if (current == null) throw new IOException("Not connected");
                current.post("/peer/text", bytes(one(query, "text")));
                break;
            }
            case "POST quit":
                ok(out, "OK");
                out.flush();
                if (quit != null) quit.run();
                return;
            default:
                reply(out, "404 Not Found", "text/plain", bytes("Not found"));
                return;
        }
        ok(out, "OK");
    }

    private String state() {
        StringBuilder s = new StringBuilder("{\"name\":").append(quote(name)).append(",\"code\":").append(quote(code))
            .append(",\"canQuit\":").append(quit != null).append(",\"text\":").append(quote(receivedText)).append(",\"addresses\":[");
        List<String> mine = addresses();
        for (int i = 0; i < mine.size(); i++) s.append(i > 0 ? "," : "").append(quote(mine.get(i) + ":" + port()));
        RemoteSide current = peer;
        s.append("],\"peer\":");
        if (current == null) s.append("null");
        else s.append("{\"name\":").append(quote(peerName)).append(",\"address\":").append(quote(current.address))
            .append(",\"connected\":").append(connected).append('}');
        s.append(",\"found\":[");
        boolean comma = false;
        long old = System.currentTimeMillis() - 8000;
        for (Map.Entry<String, String[]> f : found.entrySet()) {
            if (Long.parseLong(f.getValue()[1]) < old) continue;
            s.append(comma ? "," : "").append("{\"address\":").append(quote(f.getKey())).append(",\"name\":").append(quote(f.getValue()[0])).append('}');
            comma = true;
        }
        s.append("],\"jobs\":[");
        for (int i = 0; i < jobs.size(); i++) {
            Job j = jobs.get(i);
            s.append(i > 0 ? "," : "").append("{\"name\":").append(quote(j.name)).append(",\"status\":").append(quote(j.status))
                .append(",\"done\":").append(j.done).append(",\"total\":").append(j.total).append('}');
        }
        return s.append("]}").toString();
    }

    // ---- small helpers ----------------------------------------------------

    private static String one(Map<String, List<String>> query, String key) {
        List<String> values = query.get(key);
        return values == null ? "" : values.get(0);
    }

    private static void parse(String encoded, Map<String, List<String>> into) {
        for (String pair : encoded.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) into.computeIfAbsent(pair.substring(0, eq), k -> new ArrayList<>()).add(decode(pair.substring(eq + 1)));
        }
    }

    private static byte[] body(InputStream in, long length) throws IOException {
        if (length > 2_000_000) throw new IOException("Too long");
        byte[] data = new byte[(int) length];
        new DataInputStream(in).readFully(data);
        return data;
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
        return out.toByteArray();
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int b; (b = in.read()) != -1; ) {
            if (b == '\n') return new String(bytes.toByteArray(), StandardCharsets.UTF_8).replace("\r", "");
            if (bytes.size() > 32_768) throw new IOException("Header too long");
            bytes.write(b);
        }
        return null;
    }

    private static void ok(OutputStream out, String text) throws IOException {
        reply(out, "200 OK", "text/plain; charset=utf-8", bytes(text));
    }

    private static void reply(OutputStream out, String status, String type, byte[] body) throws IOException {
        out.write(bytes("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
            + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"));
        out.write(body);
    }

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }

    static String decode(String value) {
        try { return URLDecoder.decode(value, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
