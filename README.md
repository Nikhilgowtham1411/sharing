# LinkShare

Fast file and text sharing over your own Wi-Fi or phone hotspot. No internet, account or cable.
The Android app runs a small server; the PC or other phone only needs a browser.

## Use
1. Install `LinkShare.apk` from Releases and open it.
2. On the other device (same Wi-Fi), open the address shown and enter the 4-digit code, or scan the QR.
3. Drop files on the page to send them to the phone. They are saved in `Download/LinkShare`.
4. To send from the phone, tap **Add files to send**, or use **Share → LinkShare** in Gallery or Files.

Transfers are plain HTTP, so use it only on a network you trust. Stop sharing when done.

## Build
GitHub Actions builds the APK (`.github/workflows/android.yml`).

## Desktop shell
`src/` and `src-tauri/` hold an earlier Windows file browser. It is not needed for sharing.
