package com.siliconlabs.bledemo.home_screen.viewmodels

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MainActivityViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    private val viewModel = MainActivityViewModel()

    @Test
    fun permissionFlags_defaultToFalseUntilTheyAreSet() {
        assertFalse(viewModel.getIsBluetoothOn())
        assertFalse(viewModel.getIsLocationPermissionGranted())
        assertFalse(viewModel.getAreBluetoothPermissionsGranted())
        assertFalse(viewModel.getIsSetupFinished())

        viewModel.setIsBluetoothOn(true)
        viewModel.setIsLocationOn(true)
        viewModel.setIsLocationPermissionGranted(true)
        viewModel.setAreBluetoothPermissionsGranted(true)
        viewModel.setIsSetupFinished(true)
        viewModel.setIsNotificationOn(true)
        viewModel.setIsNotificationPermissionGranted(true)

        assertTrue(viewModel.getIsBluetoothOn())
        assertTrue(viewModel.isLocationOn.value!!)
        assertTrue(viewModel.getIsLocationPermissionGranted())
        assertTrue(viewModel.getAreBluetoothPermissionsGranted())
        assertTrue(viewModel.getIsSetupFinished())
        assertTrue(viewModel.isNotificationOn.value!!)
        assertTrue(viewModel.isNotificationPermissionGranted.value!!)
    }
}
