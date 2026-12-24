package com.toyobaru.btdoor.guide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WizardStateTest {

    private val meta = listOf(
        StepMeta("a", "Paso A", ReqMode.ALL, listOf("x", "y")),
        StepMeta("b", "Paso B", ReqMode.ANY, listOf("p", "q")),
        StepMeta("c", "Paso C", ReqMode.NONE, emptyList())
    )

    private fun wizard() = WizardState(meta)

    @Test
    fun initialState() {
        val w = wizard()
        assertEquals(0, w.index)
        assertEquals(StepStatus.ACTIVE, w.status("a"))
        assertEquals(StepStatus.PENDING, w.status("b"))
        assertEquals("Step 1 of 3 — Paso A", w.progressLabel())
        assertEquals(1f / 3f, w.progressFraction(), 1e-4f)
        assertFalse(w.isFirst.not())
        assertTrue(w.isFirst)
    }

    @Test
    fun allModeBlocksUntilComplete() {
        val w = wizard()
        w.setCheck("a", "x", true)
        assertFalse(w.satisfiedCurrent())
        assertFalse(w.next())
        w.setCheck("a", "y", true)
        assertTrue(w.satisfiedCurrent())
        assertTrue(w.next())
        assertEquals(1, w.index)
        assertEquals(StepStatus.DONE, w.status("a"))
        assertEquals(StepStatus.ACTIVE, w.status("b"))
    }

    @Test
    fun anyModeAcceptsOne() {
        val w = wizard()
        w.setCheck("a", "x", true); w.setCheck("a", "y", true)
        w.next()
        w.setCheck("b", "q", true)
        assertTrue(w.satisfiedCurrent())
        assertEquals(StepStatus.DONE, w.status("b")) // auto-DONE al satisfacer ANY
        assertTrue(w.next())
    }

    @Test
    fun noneModeAlwaysSatisfied() {
        val w = wizard()
        w.setCheck("a", "x", true); w.setCheck("a", "y", true); w.next()
        w.setCheck("b", "p", true); w.next()
        assertTrue(w.satisfiedCurrent())
        assertTrue(w.isLast)
        assertFalse(w.next()) // en el último paso no avanza
        assertEquals(2, w.index)
    }

    @Test
    fun backBounds() {
        val w = wizard()
        assertFalse(w.back())
        w.setCheck("a", "x", true); w.setCheck("a", "y", true)
        assertTrue(w.next())
        assertTrue(w.back())
        assertEquals(0, w.index)
        assertEquals(StepStatus.DONE, w.status("a"))
    }

    @Test
    fun uncheckRevertsDone() {
        val w = wizard()
        w.setCheck("b", "p", true)
        // b no es actual aún; saltamos
        w.jumpTo(1)
        assertTrue(w.isChecked("b", "p"))
        w.setCheck("b", "p", false)
        assertFalse(w.satisfiedCurrent())
    }

    @Test
    fun exportImportRoundTrip() {
        val w = wizard()
        w.setCheck("a", "x", true)
        w.setCheck("a", "y", true)
        w.setCheck("b", "q", true)
        w.restoreIndex(1)
        val idx = w.index
        val ex = w.exportChecks()
        val w2 = WizardState(meta)
        w2.importChecks(ex)
        w2.restoreIndex(idx)
        assertEquals(idx, w2.index)
        assertTrue(w2.isChecked("a", "x"))
        assertTrue(w2.isChecked("a", "y"))
        assertTrue(w2.isChecked("b", "q"))
        assertEquals(StepStatus.DONE, w2.status("a")) // import re-evalúa auto-DONE
    }

    @Test
    fun restoreIndexClamps() {
        val w = wizard()
        w.restoreIndex(99)
        assertEquals(2, w.index)
        w.restoreIndex(-5)
        assertEquals(0, w.index)
    }

    @Test
    fun setStatusManual() {
        val w = wizard()
        w.setStatus("c", StepStatus.DONE)
        assertEquals(StepStatus.DONE, w.status("c"))
    }
}