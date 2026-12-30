package com.nikhilgowtham.linkshare;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Files on the connected device, over its peer API. */
public final class RemoteSide implements Side {
    public final String address, code; // address is host:port

    public RemoteSide(String address, String code) { this.address = address; this.code = code; }

    HttpURLConnection open(String method, String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + address + path).openConnection(Proxy.NO_PROXY);
        c.setRequestMethod(method);
        c.setRequestProperty("X-Code", code);
        c.setConnectTimeout(4000);
        c.setReadTimeout(30_000);
        return c;
    }

    static InputStream check(HttpURLConnection c) throws IOException {
        int status = c.getResponseCode();
        if (status == 200) return c.getInputStream();
        if (status == 401) throw new IOException("Wrong code");
        if (status == 429) throw new IOException("Too many wrong codes. Restart LinkShare on the other device.");
        InputStream error = c.getErrorStream();
        throw new IOException(error == null ? "Error " + status : new String(Node.readAll(error), StandardCharsets.UTF_8));
    }

    private String text(HttpURLConnection c) throws IOException {
        try (InputStream in = check(c)) { return new String(Node.readAll(in), StandardCharsets.UTF_8); }
    }

    void post(String path, byte[] body) throws IOException {
        HttpURLConnection c = open("POST", path);
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(body.length);
        try (OutputStream out = c.getOutputStream()) { out.write(body); }
        text(c);
    }

    @Override public Listing list(String path) throws IOException {
        String[] lines = text(open("GET", "/peer/list?path=" + Node.encode(path))).split("\n");
        String[] head = lines[0].split("\t", -1);
        List<Entry> entries = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split("\t", -1);
            entries.add(new Entry(f[0].equals("D"), Long.parseLong(f[1]), Node.decode(f[2]), Node.decode(f[3])));
        }
        return new Listing(Node.decode(head[1]), head[2].equals("-") ? null : Node.decode(head[2]), entries);
    }

    @Override public String mkdir(String dir, String name) throws IOException {
        HttpURLConnection c = open("POST", "/peer/mkdir?dir=" + Node.encode(dir) + "&name=" + Node.encode(name));
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(0);
        c.getOutputStream().close();
        return text(c);
    }

    @Override public InputStream read(String path) throws IOException {
        return check(open("GET", "/peer/read?path=" + Node.encode(path)));
    }

    @Override public void write(String dir, String name, InputStream in, long size) throws IOException {
        HttpURLConnection c = open("POST", "/peer/write?dir=" + Node.encode(dir) + "&name=" + Node.encode(name));
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(size);
        boolean sent = false;
        try {
            OutputStream out = c.getOutputStream();
            byte[] buffer = new byte[256 * 1024];
            long left = size;
            while (left > 0) {
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (n == -1) throw new IOException("Transfer was interrupted");
                out.write(buffer, 0, n);
                left -= n;
            }
            out.close();
            text(c);
            sent = true;
        } finally {
            if (!sent) c.disconnect();
        }
    }
}
