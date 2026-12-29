# LinkShare

LinkShare is being built as a real Windows + Android local-network file transfer application.

## Implemented in this commit
- Windows desktop shell using Tauri 2.
- Reads the actual Windows user's home directory through the Rust backend.
- Lists real folders and files; double-click folders to browse.
- No fabricated phone, sample files, fake pairing, or simulated transfer speeds.

## Build the Windows app
Requirements: Node.js 20+, Rust stable, and Tauri 2 Windows build prerequisites.

```powershell
npm install
npm run tauri dev
npm run tauri build
```

Installer output: `src-tauri/target/release/bundle/`.

## Not implemented yet
Android storage browsing, QR pairing, authenticated LAN transport, bidirectional streaming, resumable transfers, and measured throughput. These must be implemented and tested before LinkShare can be called a working cross-device transfer product.
