package com.toyobaru.btdoor.guide

/**
 * Máquina de estados del asistente paso a paso — JVM puro (sin Android: testeable).
 * Cada paso tiene id, título, modo de cumplición (ALL/ANY/NONE) y lista de checks
 * requeridos. La UI (MainActivity) vincula checkboxes/eventos reales a este estado;
 * el estado nunca depende de views.
 */
enum class StepStatus { PENDING, ACTIVE, DONE }

enum class ReqMode { ALL, ANY, NONE }

data class StepMeta(
    val id: String,
    val title: String,
    val reqMode: ReqMode,
    val req: List<String>
)

class WizardState(steps: List<StepMeta>) {
    val stepsList: List<StepMeta> = steps.toList()

    private val checked = HashMap<String, MutableSet<String>>()
    private val status = HashMap<String, StepStatus>()

    var index: Int = 0
        private set

    init {
        require(steps.isNotEmpty()) { "wizard with 0 steps" }
        for (s in steps) {
            checked[s.id] = HashSet()
            status[s.id] = StepStatus.PENDING
        }
        status[steps[0].id] = StepStatus.ACTIVE
    }

    val current: StepMeta get() = stepsList[index]
    val isFirst: Boolean get() = index == 0
    val isLast: Boolean get() = index == stepsList.size - 1

    fun isChecked(stepId: String, item: String): Boolean =
        checked[stepId]?.contains(item) ?: false

    /** Marca un check; si el paso queda completo (ALL/ANY satisfecho) pasa a DONE solo. */
    fun setCheck(stepId: String, item: String, value: Boolean) {
        val set = checked.getOrPut(stepId) { HashSet() }
        if (value) set.add(item) else set.remove(item)
        val meta = stepsList.firstOrNull { it.id == stepId } ?: return
        if (meta.reqMode != ReqMode.NONE && satisfied(meta) && status[stepId] != StepStatus.DONE) {
            status[stepId] = StepStatus.DONE
        }
    }

    fun setStatus(stepId: String, s: StepStatus) {
        status[stepId] = s
    }

    fun status(stepId: String): StepStatus = status[stepId] ?: StepStatus.PENDING

    fun satisfied(meta: StepMeta): Boolean = when (meta.reqMode) {
        ReqMode.ALL -> meta.req.isNotEmpty() && meta.req.all { isChecked(meta.id, it) }
        ReqMode.ANY -> meta.req.any { isChecked(meta.id, it) }
        ReqMode.NONE -> true
    }

    fun satisfiedCurrent(): Boolean = satisfied(current)

    /** Avanza si el paso actual está satisfecho. false si no cumple o ya es el último. */
    fun next(): Boolean {
        if (!satisfied(current) || isLast) return false
        setStatus(current.id, StepStatus.DONE)
        index += 1
        val nx = current
        if (status(nx.id) == StepStatus.PENDING) setStatus(nx.id, StepStatus.ACTIVE)
        return true
    }

    fun back(): Boolean {
        if (isFirst) return false
        index -= 1
        if (status(current.id) == StepStatus.PENDING) setStatus(current.id, StepStatus.ACTIVE)
        return true
    }

    fun jumpTo(i: Int): Boolean {
        val c = i.coerceIn(0, stepsList.size - 1)
        if (c == index) return false
        index = c
        if (status(current.id) == StepStatus.PENDING) setStatus(current.id, StepStatus.ACTIVE)
        return true
    }

    fun progressLabel(): String =
        "Step ${index + 1} of ${stepsList.size} — ${current.title}"

    fun progressFraction(): Float = (index + 1).toFloat() / stepsList.size

    /** Serialización para SharedPreferences: checks aplanados "stepId/itemId". */
    fun exportChecks(): Set<String> {
        val out = HashSet<String>()
        for ((stepId, items) in checked) {
            for (it in items) out.add("$stepId/$it")
        }
        return out
    }

    fun importChecks(flat: Set<String>) {
        for (e in flat) {
            val slash = e.indexOf('/')
            if (slash <= 0 || slash == e.length - 1) continue
            val stepId = e.substring(0, slash)
            val item = e.substring(slash + 1)
            if (stepsList.any { it.id == stepId }) setCheck(stepId, item, true)
        }
    }

    /** Restauración de índice (sin gating: viene de preferencias guardadas). */
    fun restoreIndex(i: Int) {
        val c = i.coerceIn(0, stepsList.size - 1)
        if (c == index) return
        index = c
        if (status(current.id) == StepStatus.PENDING) setStatus(current.id, StepStatus.ACTIVE)
    }
}