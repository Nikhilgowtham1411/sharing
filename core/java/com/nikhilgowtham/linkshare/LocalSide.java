package com.nikhilgowtham.linkshare;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** Files on this device, limited to the given roots. */
public final class LocalSide implements Side {
    private final Map<String, File> roots; // label -> folder
    private final File inbox;
    private final Consumer<File> saved;

    public LocalSide(Map<String, File> roots, File inbox, Consumer<File> saved) {
        this.roots = roots; this.inbox = inbox; this.saved = saved;
    }

    private File inside(String path) throws IOException {
        File file = new File(path).getCanonicalFile();
        for (java.nio.file.Path part : file.toPath()) { // the app's own settings and window profile
            if (part.toString().equalsIgnoreCase(".linkshare")) throw new IOException("Folder is not shared");
        }
        for (File root : roots.values()) {
            if (file.toPath().startsWith(root.getCanonicalFile().toPath())) return file;
        }
        throw new IOException("Folder is not shared");
    }

    private boolean isRoot(File file) throws IOException {
        for (File root : roots.values()) if (root.getCanonicalFile().equals(file)) return true;
        return false;
    }

    @Override public Listing list(String path) throws IOException {
        List<Entry> entries = new ArrayList<>();
        if (path.isEmpty()) {
            for (Map.Entry<String, File> root : roots.entrySet()) {
                entries.add(new Entry(true, 0, root.getKey(), root.getValue().getAbsolutePath()));
            }
            return new Listing("", null, entries);
        }
        File dir = inside(path);
        File[] children = dir.listFiles();
        if (children == null) throw new IOException("Cannot open this folder");
        for (File child : children) {
            if (child.getName().startsWith(".")) continue;
            boolean folder = child.isDirectory();
            if (folder && Files.isSymbolicLink(child.toPath())) continue; // avoids endless loops
            entries.add(new Entry(folder, folder ? 0 : child.length(), child.getName(), child.getAbsolutePath()));
        }
        entries.sort((a, b) -> a.dir != b.dir ? (a.dir ? -1 : 1) : a.name.compareToIgnoreCase(b.name));
        String parent = isRoot(dir) || dir.getParent() == null ? "" : dir.getParent();
        return new Listing(dir.getAbsolutePath(), parent, entries);
    }

    private File target(String dir) throws IOException {
        if (!dir.isEmpty()) return inside(dir);
        if (!inbox.isDirectory() && !inbox.mkdirs()) throw new IOException("Cannot create the inbox folder");
        return inbox;
    }

    @Override public String mkdir(String dir, String name) throws IOException {
        File folder = unique(target(dir), clean(name));
        if (!folder.mkdir()) throw new IOException("Cannot create folder");
        return folder.getAbsolutePath();
    }

    @Override public InputStream read(String path) throws IOException {
        return new FileInputStream(inside(path));
    }

    public long size(String path) throws IOException {
        File file = inside(path);
        if (!file.isFile()) throw new IOException("Not a file");
        return file.length();
    }

    @Override public void write(String dir, String name, InputStream in, long size) throws IOException {
        File folder = target(dir);
        File part = File.createTempFile(".incoming", ".part", folder);
        try {
            try (OutputStream out = new FileOutputStream(part)) {
                byte[] buffer = new byte[256 * 1024];
                long left = size;
                while (left > 0) {
                    int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                    if (n == -1) throw new IOException("Transfer was interrupted");
                    out.write(buffer, 0, n);
                    left -= n;
                }
            }
            File done;
            synchronized (this) {
                done = unique(folder, clean(name));
                if (!part.renameTo(done)) throw new IOException("Cannot save file");
            }
            saved.accept(done);
        } finally {
            if (part.exists()) part.delete();
        }
    }

    private static File unique(File folder, String name) {
        File file = new File(folder, name);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; file.exists(); i++) file = new File(folder, base + " (" + i + ")" + extension);
        return file;
    }

    public static String clean(String name) {
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (clean.startsWith(".")) clean = clean.substring(1);
        if (clean.length() > 150) clean = clean.substring(clean.length() - 150);
        return clean.isEmpty() ? "file" : clean;
    }
}
