package com.siliconlabs.bledemo.features.demo.channel_sounding.utils

import android.content.pm.FeatureInfo
import android.content.pm.PackageManager
import com.siliconlabs.bledemo.features.demo.channel_sounding.managers.ChannelSoundingDistanceMeasurementManager
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelSoundingSupportTest {
    @Test
    fun featureFlagMatchesADeclaredKeyOrAChannelSoundingFeatureName() {
        val declared = mockk<PackageManager>()
        every { declared.hasSystemFeature("android.hardware.bluetooth.le.channel_sounding") } returns true
        every {
            declared.hasSystemFeature(match { it != "android.hardware.bluetooth.le.channel_sounding" })
        } returns false
        assertTrue(ChannelSoundingDetectorUtils.hasFeatureFlag(declared))

        val enumerated = mockk<PackageManager>()
        every { enumerated.hasSystemFeature(any()) } returns false
        every { enumerated.systemAvailableFeatures } returns arrayOf(feature("vendor.channel.sounding"))
        assertTrue(ChannelSoundingDetectorUtils.hasFeatureFlag(enumerated))

        every { enumerated.systemAvailableFeatures } returns arrayOf(feature("bluetooth"))
        assertFalse(ChannelSoundingDetectorUtils.hasFeatureFlag(enumerated))

        every { enumerated.systemAvailableFeatures } returns emptyArray()
        assertFalse(ChannelSoundingDetectorUtils.hasFeatureFlag(enumerated))
    }

    @Test
    fun stopReasonsNameRecoverablePlatformStops() {
        val reasons = ChannelSoundingDistanceMeasurementManager.StopReason

        assertFalse(reasons.isRecoverable(reasons.REASON_LOCAL_REQUEST))
        assertFalse(reasons.isRecoverable(reasons.REASON_UNSUPPORTED))
        assertTrue(reasons.isRecoverable(reasons.REASON_NO_PEERS_FOUND))
        assertEquals("NO_PEERS_FOUND", reasons.toString(reasons.REASON_NO_PEERS_FOUND))
        assertEquals("LOCAL_REQUEST", reasons.toString(reasons.REASON_LOCAL_REQUEST))
        assertEquals("UNKNOWN(9)", reasons.toString(9))
    }

    @Test
    fun readinessSummaryIncludesTheChecksThatFailed() {
        val readiness =
            ChannelSoundingDistanceMeasurementManager.Readiness(
                hasRangingPermission = false,
                hasBluetoothConnectPermission = true,
                targetDeviceSet = false,
                targetBondedIfNeeded = false,
                capabilitiesAvailable = false,
                selectedTechnologySupported = false,
                ok = false,
                missingReasons = listOf("Target device not set"),
            )

        val summary = ChannelSoundingDistanceMeasurementManager.readinessSummary(readiness)

        assertTrue(summary.contains("ok=false"))
        assertTrue(summary.contains("ranging=false"))
        assertTrue(summary.contains("Target device not set"))
    }

    private fun feature(name: String): FeatureInfo = FeatureInfo().apply { this.name = name }
}
