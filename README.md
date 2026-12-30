# LinkShare

A two-pane file manager between a Windows PC and an Android phone over Wi-Fi or hotspot. No internet or cable.

## Use
1. Install `LinkShare-Setup.exe` on the PC and `LinkShare.apk` on the phone (see Releases).
2. Allow LinkShare in the Windows Firewall prompt, and "All files access" on the phone.
3. On one device, pick the other one (or type its address) and enter its 6-digit code.
   Both devices then show both file managers.
4. Drag files or folders between panes (on a phone, long-press first), or tick them and press Send / Get.

Existing files are never overwritten. Android Share → LinkShare sends to `Download/LinkShare` on the connected device.

**Security:** whoever has a device's code can read and add files in its storage, and transfers are not encrypted.
Use a network you trust and do not share the code.

## Code
`core/` is shared (server, transfers, UI), `desktop/` is the PC app, `android/` is the phone app.
`src/` and `src-tauri/` are an earlier prototype and are not built.
