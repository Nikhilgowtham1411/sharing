package com.nikhilgowtham.linkshare;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final int PICK = 41;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private String loaded;
    private ValueCallback<Uri[]> chooser;
    private AlertDialog permission;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.setBackgroundColor(0xFF0B0913);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
        });
        web.setWebChromeClient(new WebChromeClient() { // enables "+ Files" and "+ Folder"
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (chooser != null) chooser.onReceiveValue(null);
                chooser = callback;
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK);
                return true;
            }
        });
        FrameLayout frame = new FrameLayout(this);
        frame.setFitsSystemWindows(true);
        frame.setBackgroundColor(0xFF0B0913);
        frame.addView(web);
        setContentView(frame);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (state == null) handleShare(getIntent());
    }

    @Override protected void onResume() {
        super.onResume();
        if (!Environment.isExternalStorageManager()) {
            askForFiles();
            return;
        }
        if (permission != null) permission.dismiss();
        startForegroundService(new Intent(this, ShareService.class));
        whenReady(node -> {
            if (!node.uiUrl().equals(loaded)) {
                loaded = node.uiUrl();
                web.loadUrl(loaded);
            }
        });
    }

    private void askForFiles() {
        if (permission != null && permission.isShowing()) return;
        permission = new AlertDialog.Builder(this)
            .setTitle("Allow file access")
            .setMessage("To show your files and receive transfers, turn on \"All files access\" for LinkShare.")
            .setPositiveButton("Open settings", (d, w) -> startActivity(new Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()))))
            .show();
    }

    private interface Ready { void run(Node node); }

    private void whenReady(Ready action) {
        if (isDestroyed()) return;
        Node node = ShareService.node;
        if (node != null) action.run(node);
        else main.postDelayed(() -> whenReady(action), 200);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShare(intent);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || chooser == null) return;
        List<Uri> uris = new ArrayList<>();
        if (result == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
            else if (data.getData() != null) uris.add(data.getData());
        }
        chooser.onReceiveValue(uris.toArray(new Uri[0]));
        chooser = null;
    }

    /** Files sent here from another app's Share menu go straight to the connected device. */
    @SuppressWarnings("deprecation")
    private void handleShare(Intent intent) {
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) uris.add(uri);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
            ArrayList<Uri> many = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) uris.addAll(many);
        }
        // Only content URIs: a file URI could point at this app's private files.
        uris.removeIf(uri -> !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()));
        if (uris.isEmpty()) return;
        whenReady(node -> {
            Side target = node.connectedSide();
            if (target == null) {
                Toast.makeText(this, "Connect to a device first, then share again", Toast.LENGTH_LONG).show();
                return;
            }
            new Thread(() -> {
                int sent = 0;
                for (Uri uri : uris) if (send(target, uri)) sent++;
                String result = "Sent " + sent + " of " + uris.size();
                main.post(() -> Toast.makeText(getApplicationContext(), result, Toast.LENGTH_LONG).show());
            }).start();
        });
    }

    private boolean send(Side target, Uri uri) {
        ContentResolver resolver = getApplicationContext().getContentResolver();
        String name = "file";
        long size = -1;
        try (Cursor c = resolver.query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME), s = c.getColumnIndex(OpenableColumns.SIZE);
                if (n >= 0 && c.getString(n) != null) name = c.getString(n);
                if (s >= 0 && !c.isNull(s)) size = c.getLong(s);
            }
            if (size < 0) return false;
            try (InputStream in = resolver.openInputStream(uri)) {
                target.write("", name, in, size);
                return true;
            }
        } catch (IOException | RuntimeException failed) {
            return false;
        }
    }
}
