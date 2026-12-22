package com.siliconlabs.bledemo.features.demo.matter_demo.utils

import android.content.Context
import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceIDUtilTest {
    private val context = mockk<Context>()
    private val preferences = mockk<SharedPreferences>()
    private val editor = mockk<SharedPreferences.Editor>(relaxed = true)

    @Test
    fun aNewIdStartsWithTheEnvironmentPrefixAndTheCurrentTimestamp() {
        every { context.getSharedPreferences(any(), any()) } returns preferences
        every { preferences.edit() } returns editor
        every { editor.putLong(any(), any()) } returns editor
        every { preferences.contains("device_id") } returns false

        val id = DeviceIDUtil.getNextAvailableId(context)

        assertEquals(15, id.toString().length)
        assertTrue(id.toString().startsWith("1"))
        verify { editor.putLong("device_id", id) }
    }

    @Test
    fun anExistingIdIsReusedAndTheLastIdIsOneLess() {
        every { context.getSharedPreferences(any(), any()) } returns preferences
        every { preferences.contains("device_id") } returns true
        every { preferences.getLong("device_id", any()) } returns 42L

        assertEquals(42L, DeviceIDUtil.getNextAvailableId(context))
        assertEquals(41L, DeviceIDUtil.getLastDeviceId(context))
    }

    @Test
    fun setNextAvailableIdWritesTheProvidedValue() {
        every { context.getSharedPreferences(any(), any()) } returns preferences
        every { preferences.edit() } returns editor
        every { editor.putLong(any(), any()) } returns editor

        DeviceIDUtil.setNextAvailableId(context, 99L)

        verify { editor.putLong("device_id", 99L) }
    }
}
