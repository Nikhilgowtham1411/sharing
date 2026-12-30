package com.nikhilgowtham.linkshare;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Small HTTP server for the local network. No Android classes, so it can be tested on a plain JVM. */
public final class ShareServer {
    public static final class Item {
        public final String id, name;
        public final long size; // -1 when unknown
        public Item(String id, String name, long size) { this.id = id; this.name = name; this.size = size; }
    }

    public interface Sink {
        OutputStream stream();
        void commit() throws IOException;
        void abort();
    }

    public interface Host {
        byte[] page() throws IOException;
        List<Item> items();
        InputStream open(String id) throws IOException;
        Sink create(String name) throws IOException;
        String text();
        void received(String text);
    }

    private static final int MAX_WRONG_CODES = 10;
    private static final int BUFFER = 256 * 1024;

    private final Host host;
    private final String code;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);
    private ServerSocket server;
    private int wrongCodes;

    public ShareServer(Host host, String code) { this.host = host; this.code = code; }

    public int start(int preferredPort) throws IOException {
        try { server = new ServerSocket(preferredPort); }
        catch (BindException busy) { server = new ServerSocket(0); }
        final ServerSocket listening = server;
        Thread accept = new Thread(() -> {
            while (!listening.isClosed()) {
                try {
                    Socket socket = listening.accept();
                    pool.execute(() -> serve(socket));
                } catch (IOException | RejectedExecutionException stopped) { return; }
            }
        }, "share-accept");
        accept.setDaemon(true);
        accept.start();
        return listening.getLocalPort();
    }

    public void stop() {
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    private void serve(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(30_000);
            InputStream in = new BufferedInputStream(s.getInputStream(), BUFFER);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), BUFFER);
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
            route(parts[0], parts[1], headers, in, out);
            out.flush();
        } catch (IOException ignored) {
            // The other device disconnected or cancelled.
        }
    }

    private void route(String method, String target, Map<String, String> headers, InputStream in, OutputStream out) throws IOException {
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        Map<String, String> query = new HashMap<>();
        if (q >= 0) for (String pair : target.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) query.put(pair.substring(0, eq), decode(pair.substring(eq + 1)));
        }
        if (method.equals("GET") && path.equals("/")) {
            reply(out, "200 OK", "text/html; charset=utf-8", host.page());
            return;
        }
        if (!path.startsWith("/api/")) { reply(out, "404 Not Found", "text/plain", bytes("Not found")); return; }

        String given = headers.containsKey("x-code") ? headers.get("x-code") : query.get("c");
        String denied = check(given);
        if (denied != null) { reply(out, denied, "text/plain", bytes(denied)); return; }

        if (method.equals("GET") && path.equals("/api/list")) {
            reply(out, "200 OK", "application/json; charset=utf-8", bytes(listJson()));
        } else if (method.equals("GET") && path.startsWith("/api/file/")) {
            download(path.substring("/api/file/".length()), headers.get("range"), out);
        } else if (method.equals("POST") && path.equals("/api/upload")) {
            upload(query.get("name"), headers, in, out);
        } else if (method.equals("POST") && path.equals("/api/text")) {
            long length = length(headers);
            if (length < 0 || length > 100_000) { reply(out, "413 Payload Too Large", "text/plain", bytes("Text too long")); return; }
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            if (!copy(in, body, length)) return;
            host.received(new String(body.toByteArray(), StandardCharsets.UTF_8));
            reply(out, "200 OK", "text/plain", bytes("OK"));
        } else {
            reply(out, "404 Not Found", "text/plain", bytes("Not found"));
        }
    }

    private synchronized String check(String given) {
        if (wrongCodes >= MAX_WRONG_CODES) return "429 Too Many Requests";
        if (code.equals(given)) return null;
        if (given != null && !given.isEmpty()) wrongCodes++;
        return "401 Unauthorized";
    }

    private String listJson() {
        StringBuilder json = new StringBuilder("{\"text\":").append(quote(host.text())).append(",\"files\":[");
        boolean first = true;
        for (Item item : host.items()) {
            if (!first) json.append(',');
            first = false;
            json.append("{\"id\":").append(quote(item.id)).append(",\"name\":").append(quote(item.name))
                .append(",\"size\":").append(item.size).append('}');
        }
        return json.append("]}").toString();
    }

    private void download(String id, String range, OutputStream out) throws IOException {
        Item found = null;
        for (Item item : host.items()) if (item.id.equals(id)) found = item;
        if (found == null) { reply(out, "404 Not Found", "text/plain", bytes("File is no longer shared")); return; }
        long start = 0;
        if (range != null && found.size > 0 && range.startsWith("bytes=") && range.endsWith("-")) {
            try { start = Long.parseLong(range.substring(6, range.length() - 1)); } catch (NumberFormatException ignored) { }
            if (start < 0 || start >= found.size) start = 0;
        }
        try (InputStream file = host.open(id)) {
            long left = start;
            while (left > 0) {
                long skipped = file.skip(left);
                if (skipped <= 0) throw new IOException("Cannot resume");
                left -= skipped;
            }
            StringBuilder head = new StringBuilder("HTTP/1.1 ").append(start > 0 ? "206 Partial Content" : "200 OK")
                .append("\r\nContent-Type: application/octet-stream\r\nConnection: close\r\n")
                .append("Content-Disposition: attachment; filename*=UTF-8''").append(encode(found.name)).append("\r\n");
            if (found.size >= 0) head.append("Accept-Ranges: bytes\r\nContent-Length: ").append(found.size - start).append("\r\n");
            if (start > 0) head.append("Content-Range: bytes ").append(start).append('-').append(found.size - 1).append('/').append(found.size).append("\r\n");
            out.write(bytes(head.append("\r\n").toString()));
            byte[] buffer = new byte[BUFFER];
            for (int n; (n = file.read(buffer)) != -1; ) out.write(buffer, 0, n);
        }
    }

    private void upload(String name, Map<String, String> headers, InputStream in, OutputStream out) throws IOException {
        long length = length(headers);
        if (length < 0) { reply(out, "411 Length Required", "text/plain", bytes("Length required")); return; }
        Sink sink = host.create(cleanName(name));
        boolean saved = false;
        try {
            if (copy(in, sink.stream(), length)) { sink.commit(); saved = true; }
        } finally {
            if (!saved) sink.abort();
        }
        if (saved) reply(out, "200 OK", "text/plain", bytes("OK"));
    }

    public static String cleanName(String name) {
        if (name == null) return "file";
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (clean.startsWith(".")) clean = clean.substring(1);
        if (clean.length() > 120) clean = clean.substring(clean.length() - 120);
        return clean.isEmpty() ? "file" : clean;
    }

    private static long length(Map<String, String> headers) {
        try { return Long.parseLong(headers.getOrDefault("content-length", "-1")); }
        catch (NumberFormatException bad) { return -1; }
    }

    private static boolean copy(InputStream in, OutputStream out, long length) throws IOException {
        byte[] buffer = new byte[BUFFER];
        while (length > 0) {
            int n = in.read(buffer, 0, (int) Math.min(buffer.length, length));
            if (n == -1) return false;
            out.write(buffer, 0, n);
            length -= n;
        }
        out.flush();
        return true;
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int b; (b = in.read()) != -1; ) {
            if (b == '\n') return new String(bytes.toByteArray(), StandardCharsets.UTF_8).replace("\r", "");
            if (bytes.size() > 16_384) throw new IOException("Header too long");
            bytes.write(b);
        }
        return null;
    }

    private static void reply(OutputStream out, String status, String type, byte[] body) throws IOException {
        out.write(bytes("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
            + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"));
        out.write(body);
    }

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    private static String decode(String value) {
        try { return URLDecoder.decode(value, "UTF-8"); }
        catch (UnsupportedEncodingException | IllegalArgumentException bad) { return value; }
    }

    private static String encode(String value) {
        try { return URLEncoder.encode(value, "UTF-8").replace("+", "%20"); }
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
