package com.siliconlabs.bledemo.features.demo.matter_demo.evse.presentation

import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.entity.ChargingMode
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.entity.EVStatus
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.repo.EVRepository
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.usecase.ObserveEVStatusUseCase
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.usecase.SetChargingModeUseCase
import com.siliconlabs.bledemo.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EVViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<EVRepository>()
    private lateinit var viewModel: EVViewModel

    @Test
    fun aStatusUpdateFillsTheScreenUntilThePickerChangesTheMode() {
        every { repository.observeStatus() } returns flowOf(EVStatus(40, true, ChargingMode.Manual, 12))
        coEvery { repository.setMode(any()) } returns Unit
        viewModel = EVViewModel(ObserveEVStatusUseCase(repository), SetChargingModeUseCase(repository))

        assertEquals(40, viewModel.ui.value.percent)
        assertTrue(viewModel.ui.value.connected)
        assertEquals(12L, viewModel.ui.value.remainingSeconds)

        viewModel.onChargingModeClick()
        assertTrue(viewModel.ui.value.showModePicker)
        viewModel.selectMode(ChargingMode.Quick)
        assertFalse(viewModel.ui.value.showModePicker)
        assertEquals(ChargingMode.Quick, viewModel.ui.value.mode)
        coVerify { repository.setMode(ChargingMode.Quick) }
    }

    @Test
    fun modeLabelsReplaceAnUnknownCurrentModeWithTheFirstSupportedId() {
        every { repository.observeStatus() } returns flowOf(EVStatus(0, false, ChargingMode.Manual, 0))
        viewModel = EVViewModel(ObserveEVStatusUseCase(repository), SetChargingModeUseCase(repository))

        viewModel.updateCurrentModeFromDevice(9)
        viewModel.setSupportedModeLabels(linkedMapOf(1 to "Manual", 2 to "Quick"))
        viewModel.setVehicleId("EV-42")
        viewModel.selectModeId(2)

        assertEquals(2, viewModel.ui.value.currentModeId)
        assertEquals("EV-42", viewModel.ui.value.vehicleId)
        assertEquals("Quick", viewModel.ui.value.modeLabels[2])
    }
}
