package com.siliconlabs.bledemo.features.configure.gatt_configurator.viewmodels

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.GattServer
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Service
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Uuid
import com.siliconlabs.bledemo.features.configure.gatt_configurator.utils.GattConfiguratorStorage
import com.siliconlabs.bledemo.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GattServerViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @Test
    fun validateGattServer_rejectsABlankName() {
        val viewModel = GattServerViewModel()
        viewModel.validateGattServer("")
        assertEquals(GattServerViewModel.Validation.INVALID_NAME, viewModel.validation.value)

        viewModel.validateGattServer("Heart Rate")
        assertEquals(GattServerViewModel.Validation.VALID, viewModel.validation.value)
    }

    @Test
    fun services_canBeAddedAndRemoved() {
        val viewModel = GattServerViewModel()
        val server = GattServer(name = "Server")
        viewModel.init(position = 2, gattServer = server)

        viewModel.addService(Service(name = "Battery", uuid = Uuid("180F")))
        assertEquals(0, viewModel.insertedPosition.value)
        assertEquals("Battery", viewModel.getServiceList()!!.single().name)

        viewModel.setGattServerName("Renamed")
        assertEquals("Renamed", viewModel.getGattServerName())

        viewModel.removeServiceAt(0)
        assertEquals(0, viewModel.removedPosition.value)
        assertTrue(viewModel.getServiceList()!!.isEmpty())
        assertEquals(2, viewModel.getPosition())
    }
}

class GattConfiguratorViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun createRemoveAndSwitch_keepsASingleActiveServer() {
        val storage = mockk<GattConfiguratorStorage>(relaxed = true)
        every { storage.loadGattServerList() } returns arrayListOf()
        val viewModel = GattConfiguratorViewModel(storage)

        assertFalse(viewModel.areAnyGattServers.value!!)

        viewModel.createGattServer()
        viewModel.createGattServer(GattServer(name = "Custom"))
        assertEquals(listOf("New GATT Server", "Custom"), viewModel.gattServers.value!!.map { it.name })
        assertTrue(viewModel.areAnyGattServers.value!!)
        assertEquals(1, viewModel.insertedPosition.value)

        viewModel.switchGattServerOnAt(0)
        viewModel.switchGattServerOnAt(1)
        assertFalse(viewModel.gattServers.value!![0].isSwitchedOn)
        assertTrue(viewModel.gattServers.value!![1].isSwitchedOn)
        assertEquals(0, viewModel.switchedOffPosition.value)
        verify { storage.saveActiveGattServer(viewModel.gattServers.value!![1]) }

        viewModel.switchGattServerOffAt(1)
        assertFalse(viewModel.isAnyGattServerSwitchedOn())
        verify { storage.saveActiveGattServer(null) }

        viewModel.removeGattServerAt(0)
        assertEquals(1, viewModel.gattServers.value!!.size)
        verify(atLeast = 1) { storage.saveGattServerList(any()) }
    }
}
