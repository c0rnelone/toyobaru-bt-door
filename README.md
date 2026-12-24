# toyobaru-bt-door

> **Right-to-repair research on your own head unit** (Denso GR86/BRZ).
> Usage: own unit, car parked. RAM-only in the car. **Golden rule**:
> verified full backup before live-door (phase F of the bench plan).
> License: **GPL-3** — the FT wire port derives from `usenocturne/iap2-rs` (GPL-3).

Android app (**no root**) to research/validate the **iAP2 over Bluetooth
(RFCOMM)** path toward the Denso GR86/BRZ head unit, and the post-exploit
channel (phone WiFi hotspot + HTTP script server).

## Step-by-step wizard (UX 22-dec)

The UI is a **7-step wizard** (`guide/WizardState`, pure testable JVM +
`guide/Steps` with the texts): each step explains what to do and why, has
completion checks (some automatic once the real event is detected),
navigation locked until they are met, and contextual hints when something
fails.

1. **Preparation & safety** — car parked/bench, RAM-only, backup golden rule.
2. **Pair phone ↔ radio** — with a shortcut to BT settings and the bonded list.
3. **Find the channel** — UUID probe (with a button to reconnect on the winning
   UUID), listen mode …cacaff/…cafe; if nothing responds, it is documented as
   evidence (gap #1).
4. **DETECT and iAP2 session** — raw marker probe + structured session
   (toggleable "phone sends DETECT" mode), visible states up to NORMAL.
5. **Exploit (FT chain)** — command presets (sshd/marker/id), confirmed safety
   dialog, hidden advanced options (offsets/groom/attempts).
6. **Oracle and return channel (optional)** — hotspot, wifi-join rounds ≤55,
   setup.sh + HTTP server; the first request from the radio is marked as the
   oracle.
7. **Evidence and wrap-up** — checklist of what to document + copy log to
   clipboard.

Progress (current step + checks) persists between sessions (SharedPreferences).
Raw options (hex TX, dataControl 0x40/0x00, hidden-API channels) live in
collapsible "⚙ Advanced options" sections per step.

## Architecture

- `bt/RfcommLink` — RFCOMM connection (UUID probe, listen mode, channel via
  hidden API with adb fallback), bidirectional hex pipe with log.
- `iap2/Iap2Link` — verified iAP2 link codec: DETECT `FF 55 02 00 EE 10`,
  `FF 5A` packets (9 B header: SOP+len BE16+control+seq+ack+session+checksum),
  control bits SYN=0x80/ACK=0x40/EAK=0x20/RST=0x10/SLP=0x08 (DATA = plain 0x40),
  checksum `(0x100-sum)&0xFF` (header bytes 0..7; validation sum of 9 B == 0),
  LSP `>BBHHHBB` + 3 B sessions. Sources: `iap2-protocolo` skill (verified
  against captures) + `orangecar packet.rs` + `wiomoc link_layer.py`.
- `iap2/Iap2Session` — DETECT→NEGOTIATE→NORMAL state machine: single echo of
  the marker, mirrors the peer's table/timings, bare-ACK carries the seq of the
  last DATA (does not consume sequence), cumulative ACK every `maxAck`, data
  per session (0x0A control, 0x0B EA with stream_id `>H`).
- `iap2/FtDatagram` + `iap2/ExploitRunner` — FT faithful to the harness
  (`pc_ssh.py` / `pc_marker.py`): grooming (datagram with bit1 of `0x80` clear
  → malloc(0)), setup E=BE64, trap P1=1, continuation P2≥E that copies 0x7f
  overwriting `B+0x00`=command (≤56 with NUL), `B+0x38`=&system (LE, default
  `0x3890E3F500` US v14, configurable for EU), `B+0x58`=state 5, success `0x05`
  → `case 5` → `system()`. **FT wire ported** from `usenocturne/iap2-rs
  src/session/file_transfer.rs` (GPL-3, attribution in headers): datagram =
  `[transfer_id][cmd][payload]` as FT-session DATA; create-record = `START
  0x01`; FT session deduced from the peer LSP table (type 1) + configurable
  fallback. **HU verification pending** (bench, DLT oracle).
- `post/HttpScriptServer` — pure JVM HTTP server (:8000) serving `/setup.sh`
  and `/wifi.sh`; **request log = oracle** ("the HU downloaded the script" =
  end-to-end proof of the return channel).
- `post/ScriptGen` — generator of wifi-join rounds (each ≤55 chars, iface
  mlan0/wlan0, curl/wget/udhcpc/dhclient variants) and live-door `setup.sh`
  (authorized_keys with validated pubkey, `systemctl enable sshd.socket` [unit
  exists in image but not enabled — verified 22-dec], firewall 5657 with
  busybox fallback, persistent WiFi to /data + boot unit).

## Status

Local MVP — JVM tests (link codec, FT datagrams, generators, HTTP server) +
`assembleDebug` OK. **NOT validated against a real HU**: bench gaps pending
(SDP/channel, framing, auth, over FT, re-trigger, logging-adjacency).

## Build

JDK 21 (`org.gradle.java.home` in gradle.properties) + Android SDK 34.

```sh
./gradlew test           # JVM tests
./gradlew assembleDebug  # debug APK
```

## Safety and scope

- Research on your own unit only. In the car: RAM-only, no persistence until an
  explicit decision; live-door (phase F) is persistent → backup first.
- Mechanism-level documentation lives in the public repo
  `Toyobaru-Infotainment-Turbo`; this repo adds the reference implementation
  (GPL-3).
- The T2 path of the `toyobaru-installer` repo inherits this research (RFCOMM
  HU without standard UUIDs in guest — see research doc 21-dec).
