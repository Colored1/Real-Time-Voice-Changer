package com.capji.voicechanger

import android.Manifest
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    @get:Rule
    val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @Test
    fun hotSwapNeverClips() {
        val peak = NativeEngine.offlineHotSwapPeak()
        assertTrue("peak=$peak", peak > 0.1f && peak <= 0.971f)
    }

    @Test
    fun switchingVoicesWhileRunningDoesNotCrash() {
        NativeEngine.start() // an emulator may have no usable microphone
        repeat(200) {
            NativeEngine.setParams(NativeEngine.presetParams(it % NativeEngine.presetCount()))
            Thread.sleep(10)
        }
        NativeEngine.stop()
    }

    @Test
    fun appOpensAndStartsTheService() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { VoiceController.requestStart() }
            Thread.sleep(1500)
            scenario.onActivity { VoiceController.select("builtin4") }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertEquals("builtin4", VoiceController.state.value.selectedId)
            scenario.onActivity { VoiceController.requestStop() }
            Thread.sleep(500)
        }
    }
}
