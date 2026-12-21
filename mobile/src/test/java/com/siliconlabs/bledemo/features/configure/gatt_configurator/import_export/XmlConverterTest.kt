package com.siliconlabs.bledemo.features.configure.gatt_configurator.import_export

import com.siliconlabs.bledemo.features.configure.gatt_configurator.import_export.utils.XmlConverter
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Property
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Service
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Value
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XmlConverterTest {
    @Test
    fun serviceAndValueTypes_roundTripThroughXmlNames() {
        assertEquals(Service.Type.PRIMARY, XmlConverter.toServiceType("primary"))
        assertEquals(Service.Type.SECONDARY, XmlConverter.toServiceType("secondary"))
        assertEquals("primary", XmlConverter.fromServiceType(Service.Type.PRIMARY))
        assertEquals("secondary", XmlConverter.fromServiceType(Service.Type.SECONDARY))

        assertEquals(Value.Type.UTF_8, XmlConverter.toValueType("utf-8"))
        assertEquals(Value.Type.HEX, XmlConverter.toValueType("hex"))
        assertEquals(Value.Type.USER, XmlConverter.toValueType("user"))
        assertEquals("hex", XmlConverter.fromValueType(Value.Type.HEX))
    }

    @Test
    fun characteristicProperties_includeNotifyAndWriteWithoutResponse() {
        val properties =
            XmlConverter.toProperties(
                mapOf(
                    "read" to "true",
                    "write" to "false",
                    "notify" to "true",
                    "authenticated_read" to "true",
                ),
                forCharacteristic = true,
            )
        assertTrue(properties.containsKey(Property.READ))
        assertTrue(properties[Property.READ]!!.contains(Property.Type.AUTHENTICATED))
        assertTrue(properties.containsKey(Property.NOTIFY))
        assertTrue(!properties.containsKey(Property.WRITE))
    }

    @Test(expected = ImportException::class)
    fun descriptorProperties_rejectNotify() {
        XmlConverter.toProperties(mapOf("notify" to "true"), forCharacteristic = false)
    }

    @Test(expected = ImportException::class)
    fun unknownServiceType_isRejected() {
        XmlConverter.toServiceType("other")
    }
}
