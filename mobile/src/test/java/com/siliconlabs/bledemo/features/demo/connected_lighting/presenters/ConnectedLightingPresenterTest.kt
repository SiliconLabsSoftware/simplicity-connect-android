package com.siliconlabs.bledemo.features.demo.connected_lighting.presenters

import com.siliconlabs.bledemo.bluetooth.ble.GattService
import com.siliconlabs.bledemo.features.demo.connected_lighting.models.TriggerSource
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectedLightingPresenterTest {
    private val view = mockk<ConnectedLightingPresenter.View>(relaxed = true)
    private val controller = mockk<ConnectedLightingPresenter.BluetoothController>(relaxed = true)
    private val presenter = ConnectedLightingPresenter(view, controller)

    @After
    fun tearDown() {
        presenter.cancelPeriodicReads()
    }

    @Test
    fun startShowsTheLightOffAndRegistersWithTheController() {
        verify { view.showLightState(false, TriggerSource.UNKNOWN, null) }
        verify { controller.setPresenter(presenter) }
    }

    @Test
    fun clickingTheLightRequestsTheOppositeState() {
        presenter.onLightClicked()
        verify { controller.setLightValue(true) }

        presenter.onLightUpdated(true)
        verify { view.showLightStateWithSource(true, TriggerSource.UNKNOWN, null) }

        presenter.onLightClicked()
        verify { controller.setLightValue(false) }
    }

    @Test
    fun serviceRemapsZigbeeToTheProtocolThatOwnsTheLight() {
        presenter.gattService = GattService.ProprietaryLightService
        presenter.onSourceUpdated(TriggerSource.ZIGBEE)
        verify {
            view.showTriggerSourceDetails(TriggerSource.PROPRIETARY, GattService.ProprietaryLightService)
        }

        presenter.gattService = GattService.ConnectLightService
        presenter.onSourceUpdated(TriggerSource.BUTTON)
        verify {
            view.showTriggerSourceDetails(TriggerSource.CONNECT, GattService.ConnectLightService)
        }

        presenter.gattService = GattService.ThreadLightService
        presenter.onSourceUpdated(TriggerSource.BLUETOOTH)
        verify {
            view.showTriggerSourceDetails(TriggerSource.THREAD, GattService.ThreadLightService)
        }
    }

    @Test
    fun sourceAddressIsForwardedWithTheCurrentTrigger() {
        presenter.onSourceAddressUpdated("00:11:22:33:44:55")
        verify { view.showTriggerSourceAddress("00:11:22:33:44:55", TriggerSource.UNKNOWN) }
    }

    @Test
    fun forValueReturnsTheFirstMatchAndUnknownForAMissingCode() {
        assertEquals(TriggerSource.ZIGBEE, TriggerSource.forValue(1))
        assertEquals(TriggerSource.UNKNOWN, TriggerSource.forValue(99))
    }
}
