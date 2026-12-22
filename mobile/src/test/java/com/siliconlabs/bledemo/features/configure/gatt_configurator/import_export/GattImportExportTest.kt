package com.siliconlabs.bledemo.features.configure.gatt_configurator.import_export

import com.siliconlabs.bledemo.features.configure.gatt_configurator.import_export.utils.XmlConst
import com.siliconlabs.bledemo.features.configure.gatt_configurator.import_export.utils.XmlParser
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.GattServer
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Service
import com.siliconlabs.bledemo.features.configure.gatt_configurator.models.Uuid
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
import org.kxml2.io.KXmlSerializer
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.StringReader

class GattImportExportTest {
    @Test
    fun exportThenImport_preservesServerNameAndService() {
        val server =
            GattServer(
                name = "Heart Rate",
                services =
                    arrayListOf(
                        Service(name = "HR", uuid = Uuid("180D"), type = Service.Type.PRIMARY),
                    ),
            )

        val xml = GattServerExporter(KXmlSerializer()).export(listOf(server)).getValue("heart_rate")
        val imported = import(xml)

        assertEquals("Heart Rate", imported.name)
        assertEquals(Uuid("180D"), imported.services.single().uuid)
        assertEquals("HR", imported.services.single().name)
        assertEquals(Service.Type.PRIMARY, imported.services.single().type)
    }

    @Test
    fun export_suffixesDuplicateFileNames() {
        val names =
            GattServerExporter(KXmlSerializer())
                .export(
                    listOf(GattServer(name = "Sensor"), GattServer(name = "Sensor")),
                ).keys

        assertEquals(setOf("sensor", "sensor_2"), names)
    }

    @Test(expected = ImportException::class)
    fun import_rejectsAnUnknownRootTag() {
        import("<not-gatt/>")
    }

    @Test
    fun import_readsAServiceWrittenDirectlyAsXml() {
        val imported =
            import(
                """
                <gatt name="Only Service">
                  <service uuid="180F" name="Battery" type="primary"/>
                </gatt>
                """.trimIndent(),
            )

        assertEquals("Only Service", imported.name)
        assertEquals(
            "180F",
            imported.services
                .single()
                .uuid!!
                .uuid,
        )
        assertEquals("Battery", imported.services.single().name)
        assertEquals(Service.Type.PRIMARY, imported.services.single().type)
        assertTrue(
            imported.services
                .single()
                .uuid!!
                .uuid
                .isNotBlank(),
        )
    }

    @Test
    fun xmlParser_readsAllowedAttributes() {
        val parser = pullParser("""<service uuid="180D" name="HR"/>""")
        parser.nextTag()
        val attributes = XmlParser(parser).parseTagAttributes(setOf("uuid", "name"))
        assertEquals("180D", attributes["uuid"])
        assertEquals("HR", attributes["name"])
    }

    @Test(expected = ImportException::class)
    fun xmlParser_rejectsAnUnknownAttribute() {
        val parser = mockk<XmlPullParser>()
        every { parser.attributeCount } returns 1
        every { parser.getAttributeName(0) } returns "extra"
        every { parser.getAttributeValue(0) } returns "no"
        XmlParser(parser).parseTagAttributes(setOf("uuid"))
    }

    @Test(expected = ImportException::class)
    fun xmlParser_rejectsADuplicateAttribute() {
        val parser = mockk<XmlPullParser>()
        every { parser.attributeCount } returns 2
        every { parser.getAttributeName(0) } returns "uuid"
        every { parser.getAttributeName(1) } returns "uuid"
        every { parser.getAttributeValue(any()) } returns "180D"
        XmlParser(parser).parseTagAttributes(setOf("uuid"))
    }

    @Test
    fun xmlParser_acceptsTheGattRoot() {
        val parser = pullParser("<${XmlConst.gatt}/>")
        XmlParser(parser).parseRootTagOpening()
        assertEquals(XmlConst.gatt, parser.name)
        assertEquals(XmlPullParser.START_TAG, parser.eventType)
    }

    @Test
    fun xmlParser_matchesARestrictedTagValue() {
        val parser = pullParser("<capability>cap1</capability>")
        parser.nextTag()
        assertEquals("cap1", XmlParser(parser).parseTagValue(setOf("cap1", "cap2")))
    }

    private fun import(xml: String): GattServer {
        val reader = BufferedReader(StringReader(xml))
        return GattServerImporter(reader, pullParser(xml)).readFile()
    }

    private fun pullParser(xml: String): XmlPullParser =
        KXmlParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            setInput(StringReader(xml))
        }
}
