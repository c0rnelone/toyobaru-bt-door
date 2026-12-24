package com.toyobaru.btdoor.guide

/**
 * Definición de los pasos del asistente + textos guía (en inglés para la UI).
 * Los checks referenciados aquí deben existir en el layout como cb_<paso>_<item>.
 */
object Steps {

    fun defs(): List<StepMeta> = listOf(
        StepMeta("prep", "Preparation & safety", ReqMode.ALL,
            listOf("parada", "movil", "ramonly")),
        StepMeta("pair", "Pair phone ↔ radio", ReqMode.ALL,
            listOf("pairing", "seleccion")),
        StepMeta("canal", "Find the radio channel", ReqMode.ANY,
            listOf("conectado", "sin_resultado")),
        StepMeta("sesion", "DETECT and iAP2 session", ReqMode.ANY,
            listOf("normal", "sin_normal")),
        StepMeta("exploit", "Exploit (FT chain)", ReqMode.ALL,
            listOf("seguro")),
        StepMeta("post", "Oracle and return channel (optional)", ReqMode.NONE,
            emptyList()),
        StepMeta("cierre", "Evidence and wrap-up", ReqMode.NONE,
            emptyList())
    )

    val CHECK_ITEMS: Map<String, List<String>> = mapOf(
        "prep" to listOf("parada", "movil", "ramonly"),
        "pair" to listOf("pairing", "seleccion"),
        "canal" to listOf("conectado", "sin_resultado"),
        "sesion" to listOf("normal", "sin_normal"),
        "exploit" to listOf("seguro"),
        "post" to listOf("backup"),
        "cierre" to listOf("done")
    )

    val INSTR: Map<String, String> = mapOf(
        "prep" to """Before touching anything, confirm this:

• Car PARKED or test bench — your own unit only.
• Ignition ON (ACC), engine off: the radio must be powered and responding.
• The exploit is RAM-only: if it fails, the radio stays off for ~3 min and recovers by itself. This app NEVER flashes anything.
• Golden rule: leaving persistence (step 6) requires a VERIFIED full backup of THAT unit first.""",

        "pair" to """1. On the radio: Settings → Bluetooth. If not bonded yet, enable visibility.
2. On the phone: "Open BT settings" and pair with the radio (the name is usually GR86 / Subaru / Toyota; the PIN is usually 0000/1234 or whatever the screen shows).
3. Accept pairing on both screens and come back here: "Refresh bonded" and select the radio in the list.""",

        "canal" to """The Denso radio probably does NOT expose the standard iAP2 UUIDs (known gap #1): the app tries candidates one by one.

A) "UUID probe" — tries each UUID and logs OK/fail in the log. If any says OK, note it and use "Connect with winning UUID".
B) "Listen …cacaff / …cafe" — if the radio initiates the connection toward the phone, it is accepted automatically and the state goes to "connected".

State "connected" = channel found. If nothing works, that is valid evidence (gaps #1/#3): check the second box and keep documenting.""",

        "sesion" to """1. Raw probe: "Send DETECT" (FF 55 02 00 EE 10). Watch the log: if the radio responds (RX line), raw framing works.
2. Structured session: "Start session". By default the app WAITS for the DETECT from the radio and echoes it once; if the radio does not send it, check "Phone sends DETECT".
3. Expected: DETECT → NEGOTIATE → NORMAL. NORMAL = link ready for FileTransfer.

If NORMAL is not reached: log RX/TX and check the DLT if you have access — valid evidence (gaps #3/#4). The DATA control byte (advanced) is arbitrated in phase C: try 40 first, then 00.""",

        "exploit" to """Only if the session reached NORMAL.

1. Command: the "sshd root" preset opens SSH on port 5657; "marker" and "id" create harmless evidence files. Free text ≤55 characters.
2. "Run FT chain": grooming (~200 records) + up to N attempts. The trigger is BLIND (no readback over the wire): verify with the oracle (step 6) or with the DLT.
3. If nothing happens after all attempts: heap adjacency did not converge (gap #7) — raise attempts in advanced options and retry.""",

        "post" to """Optional — only if the exploit fired and you want a return channel from the radio to the phone:

1. Enable the phone hotspot; enter SSID and PSK here.
2. "Generate rounds": wifi-join scripts for system() of ≤55 characters — send them from step 5 one by one (re-trigger in the same live session is [bench GAP E.4]).
3. "Generate setup.sh" with your pubkey + "Server ON": the app serves on the given port; each HTTP request from the radio = end-to-end return-channel proof (oracle).
4. If the radio joins the hotspot: SSH from the phone → ssh root@<radio-IP> -p 5657.

Golden rule: setup.sh leaves persistence — only with a prior verified backup of THAT unit.""",

        "cierre" to """Document the evidence from this session before closing:

• Winning UUID/channel (if any)
• DETECT RX: yes/no
• Session states reached
• Attempts used and exploit result
• Oracle hits (HTTP requests from the radio)

Use "Copy log" (below) and paste it into the project notes. If you got root: remember — persistence only with a prior verified backup."""
    )

    val HINT: Map<String, String> = mapOf(
        "prep" to "If you cannot confirm the first point, do not continue: no experimenting while driving.",
        "pair" to "The radio only shows up if bonded. If you do not see it: enable visibility on the radio and retry \"Refresh bonded\".",
        "canal" to "Start with \"UUID probe\". If everything fails, try listen mode (the radio must initiate).",
        "sesion" to "No RX to DETECT → the radio may use HID encapsulation (gap #3): log the evidence, do not force it.",
        "exploit" to "The trigger is blind: after \"FIRED\" verify with the oracle (step 6) or with the DLT.",
        "post" to "Each HTTP request the radio makes to this server = end-to-end return-channel proof.",
        "cierre" to "\"Copy log\" and paste it into the project notes (BT bench plan, phases B-G)."
    )
}
