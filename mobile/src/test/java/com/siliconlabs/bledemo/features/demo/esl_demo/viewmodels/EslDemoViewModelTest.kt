package com.siliconlabs.bledemo.features.demo.esl_demo.viewmodels

import android.bluetooth.BluetoothGattCharacteristic
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslCommand
import com.siliconlabs.bledemo.features.demo.esl_demo.model.EslCommandManager
import com.siliconlabs.bledemo.features.demo.esl_demo.model.QrCodeData
import com.siliconlabs.bledemo.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EslDemoViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val manager = mockk<EslCommandManager>(relaxed = true)

    @Test
    fun aDuplicateQrIsRejectedAndANewTagAsksToBeConfigured() {
        val viewModel = viewModel()
        val qr = QrCodeData("connect AA:BB:CC:DD:EE:FF", "connect", "AA:BB:CC:DD:EE:FF")

        viewModel.connectTag(qr)
        verify { manager.connectTagByQr(qr) }
        assertEquals(
            EslCommand.CONNECT,
            (viewModel.viewState.value as EslDemoViewModel.ViewState.LoadingState).commandBeingExecuted,
        )

        viewModel.handleCharacteristicChanged(response(EslCommand.CONNECT, 0x00))
        assertEquals(
            EslDemoViewModel.DialogQuery.CONFIGURE_TAG,
            (viewModel.viewState.value as EslDemoViewModel.ViewState.IdleState).dialogQuery,
        )

        viewModel.handleCharacteristicChanged(configureResponse())
        assertEquals(1, viewModel.tagsInfo.value.size)
        assertEquals(
            "AA:BB:CC:DD:EE:FF",
            viewModel.tagsInfo.value
                .single()
                .tagInfo.bleAddress,
        )

        viewModel.connectTag(qr)
        assertTrue(viewModel.actionState.value is EslDemoViewModel.ActionState.TagAlreadyExists)
    }

    @Test
    fun aFailedCommandClearsTheLoadingState() {
        val viewModel = viewModel()

        viewModel.handleCharacteristicChanged(response(EslCommand.PING, 0x01))

        assertTrue(viewModel.viewState.value is EslDemoViewModel.ViewState.IdleState)
        assertEquals(
            EslCommand.PING,
            (viewModel.actionState.value as EslDemoViewModel.ActionState.CommandError).failedCommand,
        )
    }

    @Test
    fun togglingOneLedFlipsOnlyThatTag() {
        val viewModel = viewModel()
        viewModel.connectTag(QrCodeData("connect AA:BB:CC:DD:EE:FF", "connect", "AA:BB:CC:DD:EE:FF"))
        viewModel.handleCharacteristicChanged(response(EslCommand.CONNECT, 0x00))
        viewModel.handleCharacteristicChanged(configureResponse(eslId = 4))

        viewModel.handleCharacteristicChanged(response(EslCommand.TOGGLE_LED, 0x00, 4))

        assertTrue(
            viewModel.tagsInfo.value
                .single()
                .tagInfo.isLedOn,
        )
        viewModel.handleCharacteristicChanged(response(EslCommand.TOGGLE_LED, 0x00, 4))
        assertFalse(
            viewModel.tagsInfo.value
                .single()
                .tagInfo.isLedOn,
        )
    }

    @Test
    fun silenceForTenSecondsReportsATimeout() {
        val viewModel = viewModel()

        viewModel.startTimeoutCount()
        mainDispatcherRule.dispatcher.scheduler.advanceTimeBy(10_000)
        mainDispatcherRule.dispatcher.scheduler.runCurrent()

        assertTrue(viewModel.actionState.value is EslDemoViewModel.ActionState.Timeout)
    }

    private fun viewModel(): EslDemoViewModel = EslDemoViewModel().also { it.setEslCommandManager(manager) }

    private fun response(
        command: EslCommand,
        status: Int,
        extra: Int? = null,
    ): BluetoothGattCharacteristic {
        val bytes = mutableListOf(command.code.toByte(), status.toByte())
        if (extra != null) bytes.add(extra.toByte())
        return mockk<BluetoothGattCharacteristic>().also {
            every { it.uuid } returns com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic.EslControlPoint.uuid
            every { it.value } returns bytes.toByteArray()
        }
    }

    private fun configureResponse(eslId: Int = 4): BluetoothGattCharacteristic {
        val raw = ByteArray(22)
        raw[0] = EslCommand.CONFIGURE.code.toByte()
        raw[1] = 0
        raw[2] = eslId.toByte()
        raw[3] = 2
        raw[4] = 1
        "AA:BB:CC:DD:EE:FF".toByteArray().copyInto(raw, destinationOffset = 5)
        return mockk<BluetoothGattCharacteristic>().also {
            every { it.uuid } returns com.siliconlabs.bledemo.bluetooth.ble.GattCharacteristic.EslControlPoint.uuid
            every { it.value } returns raw
        }
    }
}
