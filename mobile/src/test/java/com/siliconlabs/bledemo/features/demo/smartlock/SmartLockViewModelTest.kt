package com.siliconlabs.bledemo.features.demo.smartlock

import android.bluetooth.BluetoothGattCharacteristic
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.siliconlabs.bledemo.features.demo.smartlock.models.LockState
import com.siliconlabs.bledemo.features.demo.smartlock.models.LockUIState
import com.siliconlabs.bledemo.features.demo.smartlock.utils.DebouncedUpdater
import com.siliconlabs.bledemo.features.demo.smartlock.viewmodels.SmartLockBleViewModel
import com.siliconlabs.bledemo.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SmartLockBleViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun notificationBytes_mapToLockState() {
        val viewModel = SmartLockBleViewModel()
        viewModel.handleLockStateChanges(characteristic(0x00))
        assertEquals(LockState.LOCKED, viewModel.lockState.value)

        viewModel.handleLockStateChanges(characteristic(0x01))
        assertEquals(LockState.UNLOCKED, viewModel.lockState.value)

        viewModel.handleLockStateChanges(characteristic(0x07))
        assertEquals(LockState.UNKNOWN, viewModel.lockState.value)
    }

    @Test
    fun emptyNotification_leavesThePreviousState() {
        val viewModel = SmartLockBleViewModel()
        viewModel.handleLockStateChanges(characteristic(0x00))
        viewModel.handleLockStateChanges(mockk { every { value } returns byteArrayOf() })
        assertEquals(LockState.LOCKED, viewModel.lockState.value)
    }

    @Test
    fun userCommands_updateBothLockAndUiState() {
        val viewModel = SmartLockBleViewModel()
        viewModel.lockState()
        assertEquals(LockState.LOCKED, viewModel.lockState.value)
        assertEquals(LockUIState.LOCKED, viewModel.lockUIState.value)

        viewModel.unLockState()
        assertEquals(LockState.UNLOCKED, viewModel.lockState.value)
        assertEquals(LockUIState.UNLOCKED, viewModel.lockUIState.value)

        viewModel.queryLockState()
        assertEquals(LockState.UNKNOWN, viewModel.lockState.value)
    }

    @Test
    fun singleByteRead_becomesTheUiStateAfterTheDebounce() {
        val viewModel = SmartLockBleViewModel()
        viewModel.handleReadLockState(characteristic(0x01))
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(400)
        mainDispatcherRule.dispatcher.scheduler.runCurrent()
        assertEquals(LockUIState.UNLOCKED, viewModel.lockUIState.value)
    }

    @Test
    fun legacyThreeByteRead_recognizesLockedAndUnlocked() {
        val viewModel = SmartLockBleViewModel()
        viewModel.handleReadLockState(characteristic(9, 1, 1))
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(400)
        mainDispatcherRule.dispatcher.scheduler.runCurrent()
        assertEquals(LockUIState.LOCKED, viewModel.lockUIState.value)

        viewModel.resetDebouncers()
        viewModel.handleReadLockState(characteristic(11, 1, 0))
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(400)
        mainDispatcherRule.dispatcher.scheduler.runCurrent()
        assertEquals(LockUIState.UNLOCKED, viewModel.lockUIState.value)
    }

    private fun characteristic(vararg values: Int): BluetoothGattCharacteristic =
        mockk {
            every { value } returns values.map { it.toByte() }.toByteArray()
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DebouncedUpdaterTest {
    @Test
    fun userCommand_isAppliedImmediatelyAndSuppressesADifferentUpdate() =
        runTest {
            val updater = DebouncedUpdater<String>(this, debounceMs = 50, commandSuppressMs = 5_000)
            val applied = mutableListOf<String>()

            updater.applyUserCommand("locked") { applied.add(it) }
            updater.scheduleIncoming("unlocked") { applied.add(it) }
            advanceTimeBy(50)
            runCurrent()

            assertEquals(listOf("locked"), applied)
        }

    @Test
    fun incomingValue_isAppliedOnceTheDebounceElapses() =
        runTest {
            val updater = DebouncedUpdater<String>(this, debounceMs = 50, commandSuppressMs = 0)
            val applied = mutableListOf<String>()

            updater.scheduleIncoming("unlocked") { applied.add(it) }
            assertEquals(emptyList<String>(), applied)
            advanceTimeBy(50)
            runCurrent()
            assertEquals(listOf("unlocked"), applied)
        }

    @Test
    fun reset_dropsAPendingUpdate() =
        runTest {
            val updater = DebouncedUpdater<String>(this, debounceMs = 50, commandSuppressMs = 0)
            val applied = mutableListOf<String>()
            updater.scheduleIncoming("unlocked") { applied.add(it) }
            updater.reset()
            advanceTimeBy(50)
            runCurrent()
            assertEquals(emptyList<String>(), applied)
        }
}
