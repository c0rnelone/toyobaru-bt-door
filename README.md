# toyobaru-bt-door

⚠️ **Repo PRIVADO** — contiene lógica de exploit (porte del harness privado).
**Nunca publicar** en repos públicos (`c0rnelone/Toyobaru-*` = documentación a nivel
mecanismo, sin código de payload). Uso: unidad propia, coche parado. RAM-only en
coche. **Regla de oro**: backup full verificado antes de live-door (fase F del plan
de banco).

App Android (**sin root**) para investigar/validar la vía **iAP2 por Bluetooth
(RFCOMM)** hacia la HU Denso GR86/BRZ, y el canal post-exploit (hotspot WiFi del
móvil + servidor HTTP de scripts).

## Asistente paso a paso (UX 22-dic)

La UI es un **wizard de 7 pasos** (`guide/WizardState` JVM puro testeable +
`guide/Steps` con los textos): cada paso explica qué hacer y por qué, tiene
checks de completación (algunos automáticos al detectarse el evento real),
avances bloqueados hasta cumplirlos, y pistas contextuales cuando algo falla.

1. **Preparación y seguridad** — coche parado/banco, RAM-only, regla de oro del backup.
2. **Emparejar móvil ↔ radio** — con acceso directo a ajustes BT y lista de pareados.
3. **Encontrar el canal** — sonda de UUIDs (con botón de reconectar al UUID ganador),
   modo escucha …cacaff/…cafe; si nada responde, se documenta como evidencia (gap #1).
4. **DETECT y sesión iAP2** — prueba cruda del marker + sesión estructurada
   (modo "el móvil envía DETECT" conmutable), estados visibles hasta NORMAL.
5. **Exploit (cadena FT)** — presets de comando (sshd/marker/id), diálogo de
   seguridad confirmado, avanzadas (offsets/groom/intentos) ocultas.
6. **Oráculo y canal de vuelta (opcional)** — hotspot, rounds wifi-join ≤55,
   setup.sh + servidor HTTP; la primera petición de la radio se marca como oráculo.
7. **Evidencia y cierre** — checklist de qué documentar + copiar log al portapapeles.

El progreso (paso actual + checks) persiste entre sesiones (SharedPreferences).
Las opciones crudas (hex TX, dataControl 0x40/0x00, canales hidden API) quedan
en secciones "⚙ Opciones avanzadas" plegables por paso.

## Arquitectura

- `bt/RfcommLink` — conexión RFCOMM (sonda de UUIDs, modo escucha, canal por hidden
  API con fallback adb), pipe hex bidireccional con log.
- `iap2/Iap2Link` — codec de link iAP2 verificado: DETECT `FF 55 02 00 EE 10`,
  paquetes `FF 5A` (cabecera 9 B: SOP+len BE16+control+seq+ack+session+checksum),
  bits control SYN=0x80/ACK=0x40/EAK=0x20/RST=0x10/SLP=0x08 (DATA = 0x40 puro),
  checksum `(0x100-suma)&0xFF` (cabecera bytes 0..7; validación suma 9 B == 0),
  LSP `>BBHHHBB` + sesiones de 3 B. Fuentes: skill `iap2-protocolo` (verificado
  contra capturas) + `orangecar packet.rs` + `wiomoc link_layer.py`.
- `iap2/Iap2Session` — máquina de estados DETECT→NEGOTIATE→NORMAL: eco único del
  marker, espeja la tabla/timings del peer, bare-ACK lleva el seq del último DATA
  (no consume secuencia), ACK acumulativo cada `maxAck`, datos por sesión
  (0x0A control, 0x0B EA con stream_id `>H`).
- `iap2/FtDatagram` + `iap2/ExploitRunner` — FT fiel al harness (`pc_ssh.py` /
  `pc_marker.py`): grooming (datagrama `0x80` bit1 claro → malloc(0)), setup
  E=BE64, trampa P1=1, continuación P2≥E que copia 0x7f pisando `B+0x00`=comando
  (≤56 con NUL), `B+0x38`=&system (LE, default `0x3890E3F500` US v14,
  configurable para EU), `B+0x58`=estado 5, success `0x05` → `case 5` →
  `system()`. **Sobre wire FT porteado** de `usenocturne/iap2-rs
  src/session/file_transfer.rs` (GPL-3, atribución en cabeceras): datagrama =
  `[transfer_id][cmd][payload]` como DATA de sesión FT; create-record =
  `START 0x01`; sesión FT deducida de la tabla LSP del peer (tipo 1) + fallback
  configurable. **Verificación HU pendiente** (banco, DLT oracle).
- `post/HttpScriptServer` — servidor HTTP puro JVM (:8000) que sirve `/setup.sh`
  y `/wifi.sh`; **log de peticiones = oráculo** («la HU bajó el script» = prueba
  end-to-end del canal de vuelta).
- `post/ScriptGen` — generador de rounds wifi-join (cada uno ≤55 chars, iface
  mlan0/wlan0, variantes curl/wget/udhcpc/dhclient) y `setup.sh` de live-door
  (authorized_keys con pubkey validada, `systemctl enable sshd.socket` [unidad
  existe en imagen pero no habilitada — verificado 22-dic], firewall 5657 con
  fallback busybox, WiFi persistente a /data + unidad de arranque).

## Estado

MVP local — tests JVM (codec link, datagramas FT, generadores, servidor HTTP) +
`assembleDebug` OK. **NO validada contra HU real**: los gaps de banco están en
`~/fw-intake/gr86/SESION-BT-BANCO-PLAN-2026-12-22.md` (SDP/canal, framing,
auth, sobre FT, re-trigger, logging-adyacencia).

## Build

JDK 21 (`org.gradle.java.home` en gradle.properties) + Android SDK 34.

```sh
./gradlew test           # tests JVM
./gradlew assembleDebug  # APK debug
```

## Seguridad y alcance

- Solo para investigación en unidad propia. En coche: RAM-only, sin persistencia
  hasta decisión explícita; la live-door (fase F) es persistente → backup antes.
- El código de exploit (datagramas FT, offsets, runner) vive SOLO aquí (privado).
- La vía T2 del repo `toyobaru-installer` hereda esta investigación (RFCOMM HU
  sin UUIDs estándar en guest — ver doc de investigación 21-dic).
