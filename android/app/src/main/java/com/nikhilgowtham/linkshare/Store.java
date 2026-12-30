package com.nikhilgowtham.linkshare;

import android.net.Uri;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** State shared by the screen and the background service. */
final class Store {
    static final class Shared {
        final ShareServer.Item item;
        final Uri uri;
        Shared(Uri uri, String name, long size) {
            this.uri = uri;
            this.item = new ShareServer.Item(UUID.randomUUID().toString(), name, size);
        }
    }

    static final List<Shared> files = new CopyOnWriteArrayList<>();
    static final List<String> received = new CopyOnWriteArrayList<>();
    static volatile String textToSend = "";
    static volatile String textReceived = "";
    static volatile String code = "";
    static volatile int port = 0; // 0 = not sharing
    static volatile Runnable onChange;

    static void changed() {
        Runnable r = onChange;
        if (r != null) r.run();
    }
}
