package com.siliconlabs.bledemo.features.demo.matter_demo.dishwasher_demo.viewmodel

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Observer
import com.siliconlabs.bledemo.features.demo.matter_demo.dishwasher_demo.repo.MatterDishWasherRepository
import com.siliconlabs.bledemo.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DishwasherViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<MatterDishWasherRepository>(relaxed = true)
    private val viewModel = DishwasherViewModel(repository)

    @Test
    fun deviceId_canBeStoredAndReadBack() {
        viewModel.setDeviceId(42)
        assertEquals(42L, viewModel.getDeviceId())
    }

    @Test
    fun energyValues_areSavedAndReadThroughTheRepository() {
        every { repository.getTotalEnergyConsumption() } returns 3.5f
        every { repository.getAverageEnergyPerCycle() } returns 1.25f
        every { repository.getCompletedCycleCount() } returns 4

        viewModel.saveTotalEnergyConsumption(3.5f)
        viewModel.saveAverageEnergyPerCycle(1.25f)
        viewModel.saveCompletedCycleCount(4)

        verify { repository.saveTotalEnergyConsumption(3.5f) }
        verify { repository.saveAverageEnergyPerCycle(1.25f) }
        verify { repository.saveCompletedCycleCount(4) }
        assertEquals(3.5f, observed(viewModel.getTotalEnergyConsumption()))
        assertEquals(1.25f, observed(viewModel.getAverageEnergyPerCycle()))
        assertEquals(4, observed(viewModel.getCompletedCycleCount()))
    }

    private fun <T> observed(liveData: androidx.lifecycle.LiveData<T>): T {
        var value: T? = null
        val observer = Observer<T> { value = it }
        liveData.observeForever(observer)
        liveData.removeObserver(observer)
        return value!!
    }
}
