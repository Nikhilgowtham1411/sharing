package com.nikhilgowtham.linkshare;

import java.io.*;
import java.util.*;

/** One end of a transfer: this device or the connected one. */
public interface Side {
    final class Entry {
        public final boolean dir;
        public final long size;
        public final String name, path;
        public Entry(boolean dir, long size, String name, String path) {
            this.dir = dir; this.size = size; this.name = name; this.path = path;
        }
    }

    final class Listing {
        public final String path, parent; // path "" is the list of roots; parent null there
        public final List<Entry> entries;
        public Listing(String path, String parent, List<Entry> entries) {
            this.path = path; this.parent = parent; this.entries = entries;
        }
    }

    Listing list(String path) throws IOException;
    /** Creates a new folder, renaming if the name is taken. Returns its path. */
    String mkdir(String dir, String name) throws IOException;
    InputStream read(String path) throws IOException;
    /** Saves a new file without replacing an existing one. An empty dir means the inbox. */
    void write(String dir, String name, InputStream in, long size) throws IOException;
}
