package com.siliconlabs.bledemo.features.configure.advertiser.viewmodels

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import com.siliconlabs.bledemo.features.configure.advertiser.models.Advertiser
import com.siliconlabs.bledemo.features.configure.advertiser.models.AdvertiserData
import com.siliconlabs.bledemo.features.configure.advertiser.utils.AdvertiserStorage
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AdvertiserViewModelTest {
    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    @Test
    fun createCopyAndUpdate_persistsTheList() {
        val storage = mockk<AdvertiserStorage>(relaxed = true)
        every { storage.loadAdvertiserList() } returns arrayListOf()
        every { storage.isAdvertisingBluetoothInfoChecked() } returns true
        val viewModel = AdvertiserViewModel(storage)

        assertFalse(viewModel.areAnyAdvertisers.value!!)

        viewModel.createAdvertiser()
        val original = viewModel.advertisers.value!!.single()
        viewModel.copyAdvertiser(original)
        assertEquals(2, viewModel.advertisers.value!!.size)
        assertEquals(1, viewModel.insertedPosition.value)
        assertTrue(viewModel.areAnyAdvertisers.value!!)

        val updated = AdvertiserData()
        viewModel.updateAdvertiser(0, updated)
        assertEquals(updated, viewModel.advertisers.value!![0].data)
        assertEquals(0, viewModel.changedPosition.value)
        verify(atLeast = 1) { storage.storeAdvertiserList(any()) }
    }

    @Test
    fun factory_createsTheViewModelWithTheSameStorage() {
        val storage = mockk<AdvertiserStorage>(relaxed = true)
        every { storage.loadAdvertiserList() } returns arrayListOf(Advertiser())
        every { storage.isAdvertisingBluetoothInfoChecked() } returns true

        val viewModel =
            AdvertiserViewModel
                .Factory(storage)
                .create(AdvertiserViewModel::class.java)

        assertEquals(1, viewModel.advertisers.value!!.size)
    }
}
