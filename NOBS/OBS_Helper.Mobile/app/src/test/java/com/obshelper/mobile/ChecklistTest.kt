package com.obshelper.mobile

import com.obshelper.mobile.session.CheckStatus
import com.obshelper.mobile.session.ChecklistEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecklistTest {

    private fun healthy() = ChecklistEvaluator.Input(
        paired = true,
        online = true,
        obsConnected = true,
        sidecarRunning = true,
        cameraPermission = true,
        microphonePermission = true,
        notificationPermission = true,
        wifi = true,
        batteryPercent = 80,
        withAudio = true,
    )

    @Test
    fun healthyInputPassesEverything() {
        val items = ChecklistEvaluator.evaluate(healthy())
        assertTrue(items.all { it.status == CheckStatus.Pass })
        assertTrue(ChecklistEvaluator.canStart(items))
        assertEquals(9, items.size)
    }

    @Test
    fun missingCameraBlocksStart() {
        val items = ChecklistEvaluator.evaluate(healthy().copy(cameraPermission = false))
        assertFalse(ChecklistEvaluator.canStart(items))
        val camera = items.first { it.id == ChecklistEvaluator.Camera }
        assertEquals(CheckStatus.Fail, camera.status)
    }

    @Test
    fun lowBatteryBlocksOnlyWhenCritical() {
        val warn = ChecklistEvaluator.evaluate(healthy().copy(batteryPercent = 20))
        assertEquals(CheckStatus.Warn, warn.first { it.id == ChecklistEvaluator.Battery }.status)
        assertTrue(ChecklistEvaluator.canStart(warn))
        val fail = ChecklistEvaluator.evaluate(healthy().copy(batteryPercent = 5))
        assertEquals(CheckStatus.Fail, fail.first { it.id == ChecklistEvaluator.Battery }.status)
        assertFalse(ChecklistEvaluator.canStart(fail))
    }

    @Test
    fun cellularNetworkIsWarningOnly() {
        val items = ChecklistEvaluator.evaluate(healthy().copy(wifi = false))
        assertEquals(CheckStatus.Warn, items.first { it.id == ChecklistEvaluator.Network }.status)
        assertTrue(ChecklistEvaluator.canStart(items))
    }

    @Test
    fun audioDisabledSkipsMicrophoneRow() {
        val items = ChecklistEvaluator.evaluate(healthy().copy(withAudio = false, microphonePermission = false))
        assertTrue(items.none { it.id == ChecklistEvaluator.Microphone })
        assertTrue(ChecklistEvaluator.canStart(items))
    }

    @Test
    fun offlineFailsNetwork() {
        val items = ChecklistEvaluator.evaluate(healthy().copy(online = false))
        assertEquals(CheckStatus.Fail, items.first { it.id == ChecklistEvaluator.Network }.status)
        assertFalse(ChecklistEvaluator.canStart(items))
    }
}
