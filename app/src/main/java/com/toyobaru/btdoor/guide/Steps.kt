package com.toyobaru.btdoor.guide

/**
 * Definición de los pasos del asistente + textos guía (español).
 * Los checks referenciados aquí deben existir en el layout como cb_<paso>_<item>.
 */
object Steps {

    fun defs(): List<StepMeta> = listOf(
        StepMeta("prep", "Preparación y seguridad", ReqMode.ALL,
            listOf("parada", "movil", "ramonly")),
        StepMeta("pair", "Emparejar móvil ↔ radio", ReqMode.ALL,
            listOf("pairing", "seleccion")),
        StepMeta("canal", "Encontrar el canal de la radio", ReqMode.ANY,
            listOf("conectado", "sin_resultado")),
        StepMeta("sesion", "DETECT y sesión iAP2", ReqMode.ANY,
            listOf("normal", "sin_normal")),
        StepMeta("exploit", "Exploit (cadena FT)", ReqMode.ALL,
            listOf("seguro")),
        StepMeta("post", "Oráculo y canal de vuelta (opcional)", ReqMode.NONE,
            emptyList()),
        StepMeta("cierre", "Evidencia y cierre", ReqMode.NONE,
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
        "prep" to """Antes de tocar nada, confirma esto:

• Coche PARADO o banco de pruebas — unidad propia solamente.
• Contacto ON (ACC), motor parado: la radio debe estar encendida y respondiendo.
• El exploit es RAM-only: si falla, la radio queda ~3 min apagada y se recupera sola. Esta app NUNCA flashea nada.
• Regla de oro: dejar persistencia (paso 6) exige antes un backup completo VERIFICADO de ESA unidad.""",

        "pair" to """1. En la radio: Ajustes → Bluetooth. Si no está emparejada, activa la visibilidad.
2. En el móvil: «Abrir ajustes BT» y empareja con la radio (el nombre suele ser GR86 / Subaru / Toyota; el PIN habitual es 0000/1234 o el que muestre la pantalla).
3. Acepta el emparejamiento en las dos pantallas y vuelve aquí: «Actualizar pareados» y selecciona la radio en la lista.""",

        "canal" to """La radio Denso probablemente NO expone los UUIDs iAP2 estándar (gap #1 conocido): la app prueba candidatos uno a uno.

A) «Sonda UUIDs» — intenta cada UUID y registra OK/fail en el log. Si alguno dice OK, anótalo y usa «Conectar con UUID ganador».
B) «Escucha …cacaff / …cafe» — si la radio inicia la conexión hacia el móvil, esta se acepta sola y el estado pasa a «conectado».

Estado «conectado» = canal encontrado. Si nada funciona, es evidencia válida (gaps #1/#3): marca la segunda casilla y continúa documentando.""",

        "sesion" to """1. Prueba cruda: «Enviar DETECT» (FF 55 02 00 EE 10). Mira el log: si la radio responde (línea RX), el framing crudo funciona.
2. Sesión estructurada: «Iniciar sesión». Por defecto la app ESPERA el DETECT de la radio y lo hace eco una vez; si la radio no lo envía, marca «El móvil envía DETECT».
3. Esperado: DETECT → NEGOTIATE → NORMAL. NORMAL = enlace listo para FileTransfer.

Si no llega a NORMAL: registra RX/TX (log) y consulta el DLT si tienes acceso — es evidencia válida (gaps #3/#4). El byte de control DATA (avanzado) se arbitra en fase C: prueba 40 primero, luego 00.""",

        "exploit" to """Solo si la sesión llegó a NORMAL.

1. Comando: el preset «sshd root» abre SSH en el puerto 5657; «marker» e «id» crean ficheros de evidencia inofensivos. Texto libre ≤55 caracteres.
2. «Ejecutar cadena FT»: grooming (~200 records) + hasta N intentos. El disparo es A CIEGAS (no hay readback por el wire): comprueba con el oráculo (paso 6) o con el DLT.
3. Si tras todos los intentos no ocurre nada: la adyacencia de heap no convergió (gap #7) — sube los intentos en opciones avanzadas y reintenta.""",

        "post" to """Opcional — solo si el exploit disparó y quieres un canal de vuelta de la radio al móvil:

1. Activa el hotspot del móvil; introduce aquí SSID y PSK.
2. «Generar rounds»: scripts wifi-join en system() de ≤55 caracteres — Envíalos desde el paso 5 uno a uno (el re-trigger en la misma sesión viva es [GAP banco E.4]).
3. «Generar setup.sh» con tu pubkey + «Servidor ON»: la app sirve en el puerto indicado; cada petición HTTP de la radio = prueba de canal de vuelta end-to-end (oráculo).
4. Si la radio entra en el hotspot: SSH desde el móvil → ssh root@<IP-de-la-radio> -p 5657.

Regla de oro: setup.sh deja persistencia — solo con backup verificado previo de ESA unidad.""",

        "cierre" to """Documenta la evidencia de esta sesión antes de cerrar:

• UUID/canal ganador (si lo hubo)
• DETECT RX: sí/no
• Estados de sesión alcanzados
• Intentos usados y resultado del exploit
• Aciertos del oráculo (peticiones HTTP de la radio)

Usa «Copiar log» (abajo) y pégalo en las notas del proyecto. Si lograste root: recuerda — la persistencia solo con backup verificado previo."""
    )

    val HINT: Map<String, String> = mapOf(
        "prep" to "Si no puedes confirmar el primer punto, no continúes: no se experimenta en marcha.",
        "pair" to "La radio solo aparece si está emparejada. Si no la ves: activa visibilidad en la radio y reintenta «Actualizar pareados».",
        "canal" to "Empieza por «Sonda UUIDs». Si todo falla, prueba el modo escucha (la radio debe iniciar la conexión).",
        "sesion" to "Sin RX al DETECT → la radio puede usar encapsulado HID (gap #3): registra la evidencia, no fuerces.",
        "exploit" to "El disparo es a ciegas: tras «DISPARADO» verifica con el oráculo (paso 6) o con el DLT.",
        "post" to "Cada petición HTTP que haga la radio a este servidor = prueba de canal de vuelta end-to-end.",
        "cierre" to "«Copiar log» y pégalo en las notas del proyecto (plan de banco BT, fases B-G)."
    )
}