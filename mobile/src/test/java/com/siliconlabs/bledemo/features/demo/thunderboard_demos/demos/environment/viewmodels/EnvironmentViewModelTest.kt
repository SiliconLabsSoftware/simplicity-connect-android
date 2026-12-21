package com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.viewmodels

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.google.gson.Gson
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.blinky_thunderboard.viewmodels.BlinkyThunderboardViewModel
import com.siliconlabs.bledemo.features.demo.thunderboard_demos.demos.environment.model.TemperatureScale
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import java.util.Locale

class EnvironmentViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @Test
    fun theScaleFollowsTheSavedPreferenceAndTheControlCounterAdvances() {
        val preferences = mockk<SharedPreferences>(relaxed = true)
        every { preferences.getString("temperatureScale", null) } returns null
        val viewModel = EnvironmentViewModel(context(preferences, Locale.US))

        viewModel.checkTemperatureScale()
        assertEquals(TemperatureScale.FAHRENHEIT, viewModel.temperatureScale)

        every { preferences.getString("temperatureScale", null) } returns Gson().toJson(TemperatureScale(Locale.FRANCE))
        viewModel.checkTemperatureScale()
        assertEquals(TemperatureScale.CELSIUS, viewModel.temperatureScale)

        viewModel.incrementControlsRead()
        viewModel.incrementControlsRead()
        assertEquals(2, viewModel.controlsRead.value)
        viewModel.resetControlsRead()
        assertEquals(0, viewModel.controlsRead.value)
    }

    @Test
    fun thunderboardBlinkyStartsWithButtonsAndLedsOff() {
        val viewModel = BlinkyThunderboardViewModel()

        assertFalse(viewModel.button0.value!!)
        assertFalse(viewModel.button1.value!!)
        assertFalse(viewModel.led0.value!!)
        assertFalse(viewModel.led1.value!!)
        assertFalse(viewModel.colorLed.value!!.on)

        val pressed = BlinkyThunderboardViewModel.BUTTON_0_ON or BlinkyThunderboardViewModel.BUTTON_1_ON
        assertEquals(BlinkyThunderboardViewModel.BUTTON_0_ON, pressed and BlinkyThunderboardViewModel.BUTTON_0_ON)
        assertEquals(BlinkyThunderboardViewModel.LED_1_ON, pressed and BlinkyThunderboardViewModel.LED_1_ON)
    }

    private fun context(
        preferences: SharedPreferences,
        locale: Locale,
    ): Context {
        val configuration = Configuration()
        @Suppress("DEPRECATION")
        configuration.locale = locale
        val resources = mockk<Resources>()
        every { resources.configuration } returns configuration
        return mockk<Context>().also {
            every { it.getSharedPreferences(any(), any()) } returns preferences
            every { it.resources } returns resources
        }
    }
}
