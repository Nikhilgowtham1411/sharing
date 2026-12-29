# LinkShare

A wireless file manager for moving files directly between Windows PCs and Android devices.

## Current milestone

This repository starts with the responsive desktop UI foundation:
- Dual-pane PC and Android file browsing concept
- Drag-and-drop interaction prototype
- Transfer queue interface
- QR / pairing-code dialog UI
- Responsive dark purple and pink visual system

**Important:** this first milestone is a frontend prototype. Device discovery, secure pairing, filesystem browsing, and real P2P transfer are not implemented yet. The sample files and transfer progress are demonstration data, not real device contents or measured transfer speeds.

## Run locally

Requirements: Node.js 20+

```bash
npm install
npm run dev
```

Open the local URL printed by Vite.

## Planned architecture

- Windows desktop shell: Tauri
- Android client: Kotlin
- Pairing: QR code with short-lived authenticated session token
- Transport: direct LAN connection, with resumable chunked transfers
- Discovery: local network discovery with explicit user approval

## Performance principles

- No cloud relay for same-network transfers
- Stream files instead of loading whole files into memory
- Bounded parallel chunks, tuned to device and network
- Verify completed transfers with hashes
- Resume interrupted transfers safely
- Report measured throughput, never simulated speed
