package com.nikhilgowtham.linkshare;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.security.SecureRandom;
import java.util.*;

/** Keeps the server running while the screen is off. */
public class ShareService extends Service implements ShareServer.Host {
    static final String STOP = "com.nikhilgowtham.linkshare.STOP";
    private ShareServer server;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("share", "Sharing", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ShareService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification note = new Notification.Builder(this, "share")
            .setSmallIcon(R.drawable.ic_share)
            .setContentTitle("LinkShare is on")
            .setContentText("Devices on your Wi-Fi can connect with the code")
            .setContentIntent(open)
            .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true)
            .build();
        startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);

        if (server == null) {
            Store.code = String.format(Locale.ROOT, "%04d", new SecureRandom().nextInt(10000));
            server = new ShareServer(this, Store.code);
            try {
                Store.port = server.start(8765);
            } catch (IOException failed) {
                stopSelf();
                return START_NOT_STICKY;
            }
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "linkshare:transfer");
            wake.acquire(60 * 60 * 1000L);
            wifi = getApplicationContext().getSystemService(WifiManager.class)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "linkshare:transfer");
            wifi.acquire();
            Store.changed();
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        if (server != null) server.stop();
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        server = null;
        Store.port = 0;
        Store.changed();
        super.onDestroy();
    }

    @Override public byte[] page() throws IOException {
        try (InputStream in = getAssets().open("index.html")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    @Override public List<ShareServer.Item> items() {
        List<ShareServer.Item> items = new ArrayList<>();
        for (Store.Shared shared : Store.files) items.add(shared.item);
        return items;
    }

    @Override public InputStream open(String id) throws IOException {
        for (Store.Shared shared : Store.files) if (shared.item.id.equals(id)) {
            try {
                InputStream in = getContentResolver().openInputStream(shared.uri);
                if (in != null) return in;
            } catch (SecurityException expired) {
                throw new IOException(expired);
            }
        }
        throw new FileNotFoundException(id);
    }

    /** Saves an incoming file to Download/LinkShare. */
    @Override public ShareServer.Sink create(String name) throws IOException {
        ContentResolver resolver = getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        values.put(MediaStore.Downloads.MIME_TYPE, mime != null ? mime : "application/octet-stream");
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/LinkShare");
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Cannot create file");
        OutputStream out = resolver.openOutputStream(uri);
        if (out == null) throw new IOException("Cannot open file");
        return new ShareServer.Sink() {
            public OutputStream stream() { return out; }
            public void commit() throws IOException {
                out.close();
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                resolver.update(uri, done, null, null);
                Store.received.add(0, name);
                Store.changed();
            }
            public void abort() {
                try { out.close(); } catch (IOException ignored) { }
                resolver.delete(uri, null, null);
            }
        };
    }

    @Override public String text() { return Store.textToSend; }

    @Override public void received(String text) {
        Store.textReceived = text;
        Store.changed();
    }
}
