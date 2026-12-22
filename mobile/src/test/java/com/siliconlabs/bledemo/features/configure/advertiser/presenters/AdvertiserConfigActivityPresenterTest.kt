package com.siliconlabs.bledemo.features.configure.advertiser.presenters

import com.siliconlabs.bledemo.features.configure.advertiser.activities.IAdvertiserConfigActivityView
import com.siliconlabs.bledemo.features.configure.advertiser.enums.AdvertisingMode
import com.siliconlabs.bledemo.features.configure.advertiser.enums.DataMode
import com.siliconlabs.bledemo.features.configure.advertiser.enums.DataType
import com.siliconlabs.bledemo.features.configure.advertiser.enums.LimitType
import com.siliconlabs.bledemo.features.configure.advertiser.enums.Phy
import com.siliconlabs.bledemo.features.configure.advertiser.models.AdvertiserData
import com.siliconlabs.bledemo.features.configure.advertiser.models.DataPacket
import com.siliconlabs.bledemo.features.configure.advertiser.models.Manufacturer
import com.siliconlabs.bledemo.features.configure.advertiser.models.Service16Bit
import com.siliconlabs.bledemo.features.configure.advertiser.utils.AdvertiserStorage
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AdvertiserConfigActivityPresenterTest {
    private val view = mockk<IAdvertiserConfigActivityView>(relaxed = true)
    private val storage = mockk<AdvertiserStorage>(relaxed = true)
    private val presenter = AdvertiserConfigActivityPresenter(view, storage)
    private val data = AdvertiserData()

    @Before
    fun setUp() {
        every { storage.isAdvertisingExtensionSupported() } returns true
        every { storage.isLeCodedPhySupported() } returns true
        every { storage.isLe2MPhySupported() } returns false
        every { storage.getLeMaximumDataLength() } returns 200
        presenter.onItemReceived(data, true)
    }

    @Test
    fun prepareAdvertisingTypesUsesExtensionSupportFromStorage() {
        presenter.prepareAdvertisingTypes()

        verify {
            view.onAdvertisingTypesPrepared(
                false,
                match { it.size == 3 && it.contains(AdvertisingMode.CONNECTABLE_SCANNABLE) },
                match {
                    it ==
                        listOf(
                            AdvertisingMode.CONNECTABLE_NON_SCANNABLE,
                            AdvertisingMode.NON_CONNECTABLE_SCANNABLE,
                            AdvertisingMode.NON_CONNECTABLE_NON_SCANNABLE,
                        )
                },
            )
        }
    }

    @Test
    fun preparePhyParametersAddsCodedAndOmitsUnsupported2m() {
        presenter.preparePhyParameters()

        verify {
            view.onAdvertisingParametersPrepared(
                false,
                listOf(Phy.PHY_1M, Phy.PHY_LE_CODED),
                listOf(Phy.PHY_1M, Phy.PHY_LE_CODED),
            )
        }
    }

    @Test
    fun includingA16BitServiceReducesLegacyAdvertisingRoomByTheFlagsAndUuid() {
        val battery = Service16Bit(0x180F, "Battery")

        presenter.include16BitService(DataMode.ADVERTISING_DATA, battery)

        verify { view.updateAvailableBytes(24, 31, DataPacket.LEGACY_BYTES_LIMIT, true) }
        assertEquals("0000180f-0000-1000-8000-00805f9b34fb", battery.getUUID().toString())

        presenter.exclude16BitService(DataMode.ADVERTISING_DATA, battery)
        verify { view.updateAvailableBytes(28, 31, DataPacket.LEGACY_BYTES_LIMIT, true) }
    }

    @Test
    fun extendedNonConnectableModeDropsFlagsAndCanHideAdvertisingData() {
        presenter.setAdvertisingType(isLegacy = false, mode = AdvertisingMode.NON_CONNECTABLE_NON_SCANNABLE)

        verify { view.updateAvailableBytes(200, 200, 200, false) }

        presenter.setSupportedData(isLegacy = false, mode = AdvertisingMode.NON_CONNECTABLE_SCANNABLE)
        verify { view.onSupportedDataPrepared(false, true) }
        assertFalse(data.isAdvertisingData())
        assertTrue(data.isScanRespData())
    }

    @Test
    fun timeLimitWinsWhenBothLimitsAreSupplied() {
        presenter.setAdvertisingLimit(LimitType.TIME_LIMIT, timeLimit = 5_000, eventLimit = 9)

        assertEquals(LimitType.TIME_LIMIT, data.limitType)
        assertEquals(5_000, data.timeLimit)
        assertEquals(20, data.eventLimit)
        assertEquals(5_000L, data.getAdvertisingTime())

        data.limitType = LimitType.EVENT_LIMIT
        data.eventLimit = 4
        data.advertisingIntervalMs = 250
        assertEquals(1_000L, data.getAdvertisingTime())
        assertEquals(0L, AdvertiserData(limitType = LimitType.NO_LIMIT).getAdvertisingTime())
    }

    @Test
    fun manufacturerDataIsKeptOnTheSelectedPacket() {
        val manufacturer = Manufacturer(0x004C, byteArrayOf(0x02, 0x15))

        presenter.includeManufacturerSpecificData(DataMode.SCAN_RESPONSE_DATA, manufacturer)
        presenter.includeTxPower(DataMode.SCAN_RESPONSE_DATA)

        assertEquals(listOf(manufacturer), presenter.getManufacturers(DataMode.SCAN_RESPONSE_DATA))
        verify { view.updateAvailableBytes(28, 21, DataPacket.LEGACY_BYTES_LIMIT, true) }

        presenter.excludeServices(DataMode.ADVERTISING_DATA, DataType.COMPLETE_16_BIT)
        presenter.handleSave()
        verify { view.onSaveHandled() }
    }
}
