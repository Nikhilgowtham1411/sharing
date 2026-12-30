package com.nikhilgowtham.linkshare;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.net.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final int PICK = 41;
    private TextView address, code, hint, sharedList, receivedList, receivedText;
    private ImageView qr;
    private Button toggle, copy;
    private EditText message;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(32));

        label(root, "LinkShare", 28);
        hint = label(root, "", 14);
        address = label(root, "", 20);
        address.setTextIsSelectable(true);
        code = label(root, "", 34);
        qr = new ImageView(this);
        root.addView(qr, new LinearLayout.LayoutParams(dp(200), dp(200)));
        ((LinearLayout.LayoutParams) qr.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;

        button(root, "Add files to send", v -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(pick, PICK);
        });
        sharedList = label(root, "", 14);
        button(root, "Clear shared files", v -> { Store.files.clear(); render(); });

        message = new EditText(this);
        message.setHint("Text or link to send");
        message.setText(Store.textToSend);
        message.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { Store.textToSend = s.toString(); }
            public void afterTextChanged(Editable s) { }
        });
        root.addView(message);

        receivedText = label(root, "", 16);
        receivedText.setTextIsSelectable(true);
        copy = button(root, "Copy received text", v ->
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("LinkShare", Store.textReceived)));
        receivedList = label(root, "", 14);
        button(root, "Open Downloads", v -> startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)));
        toggle = button(root, "", v -> {
            if (Store.port == 0) startSharing();
            else startService(new Intent(this, ShareService.class).setAction(ShareService.STOP));
        });

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (state == null) handleShare(getIntent());
        startSharing();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShare(intent);
        startSharing();
    }

    @Override protected void onResume() {
        super.onResume();
        Store.onChange = () -> runOnUiThread(this::render);
        render();
    }

    @Override protected void onPause() {
        Store.onChange = null;
        super.onPause();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null) return;
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) add(clip.getItemAt(i).getUri());
        else if (data.getData() != null) add(data.getData());
        startSharing();
    }

    /** Files or text sent here from another app's Share menu. */
    @SuppressWarnings("deprecation")
    private void handleShare(Intent intent) {
        String action = intent.getAction();
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) uris.add(uri);
            else {
                CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if (text != null) message.setText(text);
            }
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> many = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (many != null) uris.addAll(many);
        }
        for (Uri uri : uris) add(uri);
    }

    private void add(Uri uri) {
        // Only content URIs: a file URI could point at this app's private files.
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return;
        String name = "file";
        long size = -1;
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int s = c.getColumnIndex(OpenableColumns.SIZE);
                if (n >= 0 && c.getString(n) != null) name = c.getString(n);
                if (s >= 0 && !c.isNull(s)) size = c.getLong(s);
            }
        } catch (RuntimeException unreadable) {
            Toast.makeText(this, "Cannot read that file", Toast.LENGTH_SHORT).show();
            return;
        }
        Store.files.add(new Store.Shared(uri, ShareServer.cleanName(name), size));
    }

    /** Starts the service, passing it read access to the shared files. */
    private void startSharing() {
        Intent start = new Intent(this, ShareService.class);
        ClipData clip = null;
        for (Store.Shared shared : Store.files) {
            if (clip == null) clip = ClipData.newRawUri("files", shared.uri);
            else clip.addItem(new ClipData.Item(shared.uri));
        }
        if (clip != null) {
            start.setClipData(clip);
            start.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        try {
            startForegroundService(start);
        } catch (SecurityException expired) {
            startForegroundService(new Intent(this, ShareService.class));
        }
        render();
    }

    private void render() {
        boolean on = Store.port != 0;
        List<String> addresses = addresses();
        toggle.setText(on ? "Stop sharing" : "Start sharing");
        if (!on) {
            hint.setText("Sharing is off.");
            address.setText("");
            code.setText("");
            qr.setImageBitmap(null);
        } else if (addresses.isEmpty()) {
            hint.setText("Connect to Wi-Fi or turn on your hotspot, then reopen the app.");
            address.setText("");
            code.setText("");
            qr.setImageBitmap(null);
        } else {
            hint.setText("On the PC or other phone (same Wi-Fi), open this in a browser, or scan the QR:");
            StringBuilder all = new StringBuilder();
            for (String ip : addresses) all.append("http://").append(ip).append(':').append(Store.port).append('\n');
            address.setText(all.toString().trim());
            code.setText("Code: " + Store.code);
            qr.setImageBitmap(qrImage("http://" + addresses.get(0) + ":" + Store.port + "/?c=" + Store.code));
        }
        StringBuilder shared = new StringBuilder(Store.files.isEmpty() ? "No files selected." : "Sharing " + Store.files.size() + " file(s):");
        for (Store.Shared file : Store.files) shared.append("\n• ").append(file.item.name);
        sharedList.setText(shared);
        boolean hasText = !Store.textReceived.isEmpty();
        receivedText.setText(hasText ? "Received text:\n" + Store.textReceived : "");
        copy.setVisibility(hasText ? Button.VISIBLE : Button.GONE);
        StringBuilder got = new StringBuilder(Store.received.isEmpty() ? "Received files are saved to Download/LinkShare." : "Received (in Download/LinkShare):");
        for (String name : Store.received) got.append("\n✓ ").append(name);
        receivedList.setText(got);
    }

    /** Local IPv4 addresses, Wi-Fi and hotspot first. Mobile data and VPN are left out. */
    private static List<String> addresses() {
        List<String> first = new ArrayList<>(), others = new ArrayList<>();
        try {
            for (NetworkInterface card : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = card.getName();
                if (!card.isUp() || card.isLoopback() || name.startsWith("rmnet") || name.startsWith("tun") || name.startsWith("ccmni")) continue;
                for (InetAddress ip : Collections.list(card.getInetAddresses())) {
                    if (!(ip instanceof Inet4Address) || !ip.isSiteLocalAddress()) continue;
                    boolean wifi = name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan");
                    (wifi ? first : others).add(ip.getHostAddress());
                }
            }
        } catch (SocketException ignored) { }
        first.addAll(others);
        return first;
    }

    private static Bitmap qrImage(String value) {
        try {
            BitMatrix matrix = new QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 400, 400);
            Bitmap image = Bitmap.createBitmap(400, 400, Bitmap.Config.RGB_565);
            for (int x = 0; x < 400; x++) for (int y = 0; y < 400; y++) image.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
            return image;
        } catch (WriterException failed) {
            return null;
        }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView label(LinearLayout parent, String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setPadding(0, dp(6), 0, dp(6));
        parent.addView(view);
        return view;
    }

    private Button button(LinearLayout parent, String text, Button.OnClickListener click) {
        Button button = new Button(this);
        button.setText(text);
        button.setOnClickListener(click);
        parent.addView(button);
        return button;
    }
}
