package com.siliconlabs.bledemo.features.demo.matter_demo.fragments

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.siliconlabs.bledemo.features.demo.matter_demo.model.MatterScannedResultModel
import com.siliconlabs.bledemo.testutil.MainDispatcherRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MatterLightSwitchViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val viewModel = MatterLightSwitchViewModel()

    @Test
    fun bindingAndAclUpdates_applyOnlyToTheNamedDevice() {
        viewModel.updateDeviceStates(listOf(device("Lamp"), device("Switch")))

        viewModel.updateDeviceBindingState("Lamp", inProgress = true)
        val binding = viewModel.deviceStates.value!!
        assertTrue(binding[0].isBindingInProgress)
        assertFalse(binding[1].isBindingInProgress)

        viewModel.updateDeviceBindingState("Lamp", inProgress = false, success = true)
        assertTrue(viewModel.deviceStates.value!![0].isBindingSuccessful)

        viewModel.updateAclWriteProgress("Switch", inProgress = true)
        assertTrue(viewModel.deviceStates.value!![1].isAclWriteInProgress)
        assertFalse(viewModel.deviceStates.value!![0].isAclWriteInProgress)
    }

    @Test
    fun unbind_clearsInProgressFlagsAndCanBeCancelled() {
        viewModel.updateDeviceStates(listOf(device("Lamp").copy(isBindingSuccessful = true)))

        viewModel.setUnbindingState("Lamp", inProgress = true)
        val unbinding = viewModel.deviceStates.value!!.single()
        assertTrue(unbinding.isUnbindingInProgress)
        assertFalse(unbinding.isBindingInProgress)
        assertTrue(unbinding.isBindingSuccessful)

        viewModel.cancelUnbindingInProgress("Lamp")
        val cancelled = viewModel.deviceStates.value!!.single()
        assertFalse(cancelled.isUnbindingInProgress)
        assertTrue(cancelled.isBindingSuccessful)

        viewModel.enableUnbindForDevice("Lamp")
        viewModel.setBindingStatus("done")
        viewModel.setACLWriteError("acl")
        viewModel.selectLightForBinding("Lamp")
        assertEquals("Lamp", viewModel.unbindEnableDeviceName.value)
        assertEquals("done", viewModel.bindingStatusText.value)
        assertEquals("acl", viewModel.aclWriteError.value)
        assertEquals("Lamp", viewModel.selectedLightNameForBinding.value)

        viewModel.resetDeviceStates()
        val reset = viewModel.deviceStates.value!!.single()
        assertFalse(reset.isBindingSuccessful)
        assertFalse(reset.isUnbindingInProgress)
        assertNull(viewModel.selectedLightNameForBinding.value)
    }

    private fun device(name: String) =
        MatterScannedResultModel(
            matterName = name,
            matterAddress = "AA:BB",
            matterType = 1,
            deviceId = 7,
            deviceType = 1,
        )
}

class MatterOvenViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun ovenHoodControls_startOffAndFollowTheLatestCommand() {
        val viewModel = MatterOvenViewModel()
        assertFalse(viewModel.getOvenOnStatus())

        viewModel.setOvenOnStatus(true)
        viewModel.setRangeHoodLightStatus(true)
        viewModel.setRangeHoodFanStatus(true)

        assertTrue(viewModel.getOvenOnStatus())
        assertTrue(viewModel.isRangeHoodLightOn.value!!)
        assertTrue(viewModel.isRangeHoodFanOn.value!!)

        viewModel.setOvenOnStatus(false)
        assertFalse(viewModel.getOvenOnStatus())
    }
}
