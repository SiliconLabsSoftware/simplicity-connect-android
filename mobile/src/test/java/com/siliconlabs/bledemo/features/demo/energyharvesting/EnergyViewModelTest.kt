package com.siliconlabs.bledemo.features.demo.energyharvesting

import android.content.Context
import com.siliconlabs.bledemo.features.demo.energyharvesting.data.PersistentVoltageLogger
import com.siliconlabs.bledemo.features.demo.energyharvesting.domain.data.FakeEnergyRepository
import com.siliconlabs.bledemo.features.demo.energyharvesting.domain.model.DeviceStatus
import com.siliconlabs.bledemo.features.demo.energyharvesting.domain.model.SensorReading
import com.siliconlabs.bledemo.features.demo.energyharvesting.domain.repository.EnergyRepository
import com.siliconlabs.bledemo.features.demo.energyharvesting.domain.usecase.GetDeviceStatusUseCase
import com.siliconlabs.bledemo.features.demo.energyharvesting.domain.usecase.GetVoltageHistoryUseCase
import com.siliconlabs.bledemo.features.demo.energyharvesting.presentation.EnergyViewModel
import com.siliconlabs.bledemo.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.nio.file.Files

class EnergyUseCaseTest {
    @Test
    fun useCases_delegateToTheRepository() =
        runTest {
            val status = DeviceStatus(dataHex = "0x01", voltageMv = 1200, voltageHex = "0x4B0")
            val history = listOf(SensorReading(0, 1200))
            val repository =
                object : EnergyRepository {
                    override suspend fun getDeviceStatus() = status

                    override suspend fun getVoltageHistory() = history
                }

            assertEquals(status, GetDeviceStatusUseCase(repository)())
            assertEquals(history, GetVoltageHistoryUseCase(repository)())
        }

    @Test
    fun fakeRepository_returnsTheDemoStatusAndFourteenSamples() =
        runTest {
            val repository = FakeEnergyRepository()
            val status = repository.getDeviceStatus()
            val history = repository.getVoltageHistory()

            assertEquals(2981, status.voltageMv)
            assertEquals("0x0BA5", status.voltageHex)
            assertEquals(14, history.size)
            assertEquals(3000, history.first().voltageMv)
            assertEquals(3233, history.last().voltageMv)
        }
}

class EnergyViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun statusRefresh_publishesTheRepositoryValue() =
        runTest {
            val status = DeviceStatus(dataHex = "0x0A", voltageMv = 2500, voltageHex = "0x9C4")
            val viewModel = viewModel(status)

            assertFalse(viewModel.ui.value.loading)
            assertEquals(status, viewModel.ui.value.status)
            settle(viewModel)
        }

    @Test
    fun failedRefresh_clearsLoadingAndLeavesStatusEmpty() =
        runTest {
            val useCase = mockk<GetDeviceStatusUseCase>()
            coEvery { useCase.invoke() } throws IllegalStateException("offline")
            val viewModel = EnergyViewModel(useCase, logger())

            assertFalse(viewModel.ui.value.loading)
            assertNull(viewModel.ui.value.status)
            settle(viewModel)
        }

    @Test
    fun deviceFields_areWrittenOntoTheCurrentStatus() =
        runTest {
            val viewModel = viewModel(DeviceStatus(dataHex = "0x0A", voltageMv = 10, voltageHex = "0xA"))

            viewModel.onDeviceAddress("AA:BB:CC:DD:EE:FF")
            viewModel.onDeviceIdentifier("180F")
            viewModel.onRssiUpdate(-62)
            viewModel.onAdvInterval(250.0)

            val status = viewModel.ui.value.status!!
            assertEquals("AA:BB:CC:DD:EE:FF", status.deviceAddress)
            assertEquals("180F", status.deviceIdentifier)
            assertEquals(-62, status.rssi)
            assertEquals(250.0, status.advIntervalMs!!, 0.001)
            settle(viewModel)
        }

    /*@Test
    fun onNewVoltage_appendsASampleAndUpdatesTheHexReading() =
        runTest {
            val logger = logger()
            val viewModel =
                EnergyViewModel(
                    GetDeviceStatusUseCase(
                        staticRepository(DeviceStatus(dataHex = "--", voltageMv = 0, voltageHex = "0x0")),
                    ),
                    logger,
                )
            waitUntil { !viewModel.ui.value.loading }

            viewModel.onNewVoltage(255)
            viewModel.onNewVoltage(256)

            assertEquals(
                listOf(255, 256),
                viewModel.ui.value.history
                    .map { it.voltageMv },
            )
            assertEquals(
                "0x100",
                viewModel.ui.value.status!!
                    .voltageHex,
            )
            assertFalse(
                viewModel.ui.value.lastTimestamp
                    .isNullOrBlank(),
            )
            waitUntil { logger.loadAll().any { it.second == 255 } }
            assertTrue(logger.loadAll().any { it.second == 255 })
            settle(viewModel)
        }*/

    private fun viewModel(status: DeviceStatus): EnergyViewModel =
        EnergyViewModel(GetDeviceStatusUseCase(staticRepository(status)), logger())

    private fun logger(): PersistentVoltageLogger {
        val directory = Files.createTempDirectory("energy-view-model").toFile()
        val context = mockk<Context>()
        every { context.filesDir } returns directory
        return PersistentVoltageLogger(context)
    }

    private fun settle(viewModel: EnergyViewModel) {
        waitUntil { !viewModel.ui.value.loading }
        Thread.sleep(200)
    }

    private fun waitUntil(
        timeoutMs: Long = 2_000,
        condition: suspend () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (kotlinx.coroutines.runBlocking { condition() }) return
            Thread.sleep(20)
        }
    }

    private fun staticRepository(status: DeviceStatus) =
        object : EnergyRepository {
            override suspend fun getDeviceStatus() = status

            override suspend fun getVoltageHistory() = emptyList<SensorReading>()
        }
}
