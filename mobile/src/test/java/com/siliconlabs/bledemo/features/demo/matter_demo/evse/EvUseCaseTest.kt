package com.siliconlabs.bledemo.features.demo.matter_demo.evse

import com.siliconlabs.bledemo.features.demo.matter_demo.evse.data.EVRepositoryImpl
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.entity.ChargingMode
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.entity.EVStatus
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.repo.EVRepository
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.usecase.ObserveEVStatusUseCase
import com.siliconlabs.bledemo.features.demo.matter_demo.evse.domain.usecase.SetChargingModeUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EvUseCaseTest {
    @Test
    fun observeAndSetMode_useTheRepository() =
        runTest {
            val repository = RecordingEvRepository()
            val observed = ObserveEVStatusUseCase(repository)().first()
            SetChargingModeUseCase(repository)(ChargingMode.SolarCharging)

            assertEquals(ChargingMode.Manual, observed.mode)
            assertEquals(ChargingMode.SolarCharging, repository.modes.single())
        }

    @Test
    fun repository_startsInManualModeAndAcceptsANewMode() =
        kotlinx.coroutines.runBlocking {
            val repository = EVRepositoryImpl()
            assertEquals(ChargingMode.Manual, repository.observeStatus().value.mode)
            assertEquals(26, repository.observeStatus().value.batteryPercent)

            repository.setMode(ChargingMode.Quick)
            assertEquals(ChargingMode.Quick, repository.observeStatus().value.mode)
        }

    private class RecordingEvRepository : EVRepository {
        val modes = mutableListOf<ChargingMode>()
        private val status =
            MutableStateFlow(
                EVStatus(batteryPercent = 26, isConnected = true, mode = ChargingMode.Manual, remainingSeconds = 60),
            )

        override fun observeStatus(): Flow<EVStatus> = status

        override suspend fun setMode(mode: ChargingMode) {
            modes.add(mode)
        }
    }
}
