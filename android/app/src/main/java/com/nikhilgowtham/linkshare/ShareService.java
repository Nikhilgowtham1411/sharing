package com.nikhilgowtham.linkshare;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.MediaScannerConnection;
import android.net.wifi.WifiManager;
import android.os.*;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import java.io.*;
import java.util.*;

/** Runs the node while the app is in the background. */
public class ShareService extends Service {
    static final String STOP = "com.nikhilgowtham.linkshare.STOP";
    static volatile Node node;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private WifiManager.MulticastLock multicast;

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
        startForeground(1, new Notification.Builder(this, "share")
            .setSmallIcon(R.drawable.ic_share)
            .setContentTitle("LinkShare is on")
            .setContentText("The connected device can manage your files")
            .setContentIntent(open)
            .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
            .setOngoing(true)
            .build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);

        if (node == null) {
            try {
                node = create();
                node.start(8765, true);
            } catch (IOException failed) {
                node = null;
                stopSelf();
                return START_NOT_STICKY;
            }
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "linkshare:transfer");
            wake.acquire(60 * 60 * 1000L);
            WifiManager manage = getApplicationContext().getSystemService(WifiManager.class);
            wifi = manage.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "linkshare:transfer");
            wifi.acquire();
            multicast = manage.createMulticastLock("linkshare:discovery");
            multicast.acquire();
        }
        return START_NOT_STICKY;
    }

    private Node create() throws IOException {
        Map<String, File> roots = new LinkedHashMap<>();
        File main = Environment.getExternalStorageDirectory();
        roots.put("Phone storage", main);
        for (StorageVolume volume : getSystemService(StorageManager.class).getStorageVolumes()) {
            File dir = volume.getDirectory();
            if (dir != null && !volume.isPrimary()) roots.put(volume.getDescription(this), dir);
        }
        LocalSide local = new LocalSide(roots, new File(main, "Download/LinkShare"),
            file -> MediaScannerConnection.scanFile(this, new String[] {file.getPath()}, null, null));
        byte[] page;
        try (InputStream in = getAssets().open("index.html")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
            page = out.toByteArray();
        }
        String name = Settings.Global.getString(getContentResolver(), Settings.Global.DEVICE_NAME);
        return new Node(name != null ? name : Build.MODEL, local, page, new File(getFilesDir(), "config.properties").toPath());
    }

    @Override public void onDestroy() {
        if (node != null) node.stop();
        node = null;
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        if (multicast != null && multicast.isHeld()) multicast.release();
        super.onDestroy();
    }
}
