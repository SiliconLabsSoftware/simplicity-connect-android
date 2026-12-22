package com.siliconlabs.bledemo.features.scan.rssi_graph.utils

import com.siliconlabs.bledemo.features.scan.rssi_graph.model.GraphPoint
import com.siliconlabs.bledemo.home_screen.viewmodels.ScanFragmentViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphDataExporterTest {
    @Test
    fun exportWritesNameAddressElapsedSecondsAndRssi() {
        val point = GraphPoint(rssi = -60, timestamp = 2_500_000_000L)
        val csv =
            GraphDataExporter().export(
                listOf(ScanFragmentViewModel.ExportDeviceState("Kit", "AA:BB:CC:DD:EE:FF", listOf(point))),
                miliTimestamp = 0L,
                nanoTimestamp = 0L,
            )

        assertEquals(2.5f, point.convertTimestampToSeconds(0L), 0.0001f)
        assertTrue(csv.contains("peripheral name"))
        assertTrue(csv.contains("Kit"))
        assertTrue(csv.contains("AA:BB:CC:DD:EE:FF"))
        assertTrue(csv.contains("2.500"))
        assertTrue(csv.contains("-60"))
    }
}
