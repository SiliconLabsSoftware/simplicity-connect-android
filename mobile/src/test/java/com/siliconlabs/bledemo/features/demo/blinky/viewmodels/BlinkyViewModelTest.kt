package com.siliconlabs.bledemo.features.demo.blinky.viewmodels

import android.bluetooth.BluetoothGattCharacteristic
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.siliconlabs.bledemo.features.demo.blinky.models.LightState
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BlinkyViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val viewModel = BlinkyViewModel()

    @Test
    fun lightStartsOffAndButtonStartsReleased() {
        assertEquals(LightState.OFF, viewModel.lightState.value)
        assertFalse(viewModel.isButtonPressed.value!!)
    }

    @Test
    fun changeLightState_movesBetweenOffAndOnThroughToggling() {
        viewModel.changeLightState()
        assertEquals(LightState.TOGGLING_ON, viewModel.lightState.value)

        viewModel.handleLightStateChanges(characteristic(1))
        assertEquals(LightState.ON, viewModel.lightState.value)

        viewModel.changeLightState()
        assertEquals(LightState.TOGGLING_OFF, viewModel.lightState.value)

        viewModel.handleLightStateChanges(characteristic(0))
        assertEquals(LightState.OFF, viewModel.lightState.value)
    }

    @Test
    fun changeLightState_ignoresAToggleThatIsAlreadyInProgress() {
        viewModel.changeLightState()
        viewModel.changeLightState()
        assertEquals(LightState.TOGGLING_ON, viewModel.lightState.value)
    }

    @Test
    fun handleButtonStateChanges_treatsOneAsPressed() {
        viewModel.handleButtonStateChanges(characteristic(1))
        assertTrue(viewModel.isButtonPressed.value!!)

        viewModel.handleButtonStateChanges(characteristic(0))
        assertFalse(viewModel.isButtonPressed.value!!)
    }

    private fun characteristic(value: Int): BluetoothGattCharacteristic =
        mockk {
            every { this@mockk.value } returns byteArrayOf(value.toByte())
        }
}
