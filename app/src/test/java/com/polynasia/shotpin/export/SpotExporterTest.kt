package com.polynasia.shotpin.export

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

class SpotExporterTest {
    private lateinit var savedLocale: Locale
    private val exporter = SpotExporter("Uncategorized", TimeZone.getTimeZone("Europe/Berlin"))

    // 2026-12-16 13:30:00 UTC
    private val created = 1_797_427_800_000L

    private val bridge = ExportSpot("Old bridge & river <dusk>\nbest in winter", "Landscape", 0xFF2E7D32.toInt(), 48.137154, 11.576124, created)
    private val bug = ExportSpot("Beetle, \"green\"", "Macro", 0xFFF9A825.toInt(), 47.5, 11.1, created)
    private val unnamed = ExportSpot("  ", null, 0xFFD32F2F.toInt(), -33.8568, 151.2153, created)

    @Before
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY) // decimal comma would break coordinates
    }

    @After
    fun tearDown() = Locale.setDefault(savedLocale)

    @Test
    fun kmlIsWellFormedWithFolderPerCategory() {
        val kml = exporter.toKml(listOf(bridge, bug, unnamed), "ShotPin")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(kml.byteInputStream())

        val folders = doc.getElementsByTagName("Folder")
        val folderNames = (0 until folders.length).map {
            ((folders.item(it) as Element).getElementsByTagName("name").item(0)).textContent
        }
        assertEquals(listOf("Landscape", "Macro", "Uncategorized"), folderNames)

        val placemark = doc.getElementsByTagName("Placemark").item(0) as Element
        assertEquals("Old bridge & river <dusk>", placemark.getElementsByTagName("name").item(0).textContent)
        assertEquals(
            "Old bridge & river <dusk>\nbest in winter",
            placemark.getElementsByTagName("description").item(0).textContent,
        )
        // KML order is longitude,latitude.
        assertEquals("11.576124,48.137154", placemark.getElementsByTagName("coordinates").item(0).textContent)
        assertEquals("2026-12-16T13:30:00Z", placemark.getElementsByTagName("when").item(0).textContent)
    }

    @Test
    fun kmlStylesUseCategoryColorsInAabbggrr() {
        val kml = exporter.toKml(listOf(bridge), "ShotPin")
        assertTrue(kml.contains("<color>ff327d2e</color>"))
        assertEquals("ff0000ff", SpotExporter.kmlColor(0xFFFF0000.toInt()))
    }

    @Test
    fun csvQuotesFieldsAndUsesDotDecimals() {
        val lines = exporter.toCsv(listOf(bug, unnamed)).split("\r\n")
        assertEquals("Name,Description,Notes,Address,Category,Latitude,Longitude,Created,Direction,Accuracy (m)", lines[0])
        assertEquals(
            "\"Beetle, \"\"green\"\"\",\"Beetle, \"\"green\"\"\",,,Macro,47.500000,11.100000,2026-12-16T13:30:00Z,,",
            lines[1],
        )
        assertEquals("Spot 2026-12-16 14:30,,,,Uncategorized,-33.856800,151.215300,2026-12-16T13:30:00Z,,", lines[2])
    }

    @Test
    fun csvHasDirectionAndAccuracy() {
        val line = exporter.toCsv(listOf(bug.copy(headingDegrees = 359.6f, accuracyMeters = 7.4f))).split("\r\n")[1]
        assertTrue(line, line.endsWith(",N 0,7"))
    }

    @Test
    fun notesFollowTheDescriptionInKmlAndHaveTheirOwnCsvColumn() {
        val withNotes = bridge.copy(notes = "  Park at the mill  ")
        val kml = exporter.toKml(listOf(withNotes), "ShotPin")
        assertTrue(
            kml.contains("<description>Old bridge &amp; river &lt;dusk&gt;\nbest in winter\n\nPark at the mill</description>"),
        )
        val row = exporter.toCsv(listOf(withNotes)).split("\r\n")[1]
        assertTrue(row.contains(",\"Old bridge & river <dusk>\nbest in winter\",Park at the mill,,Landscape,"))

        val withAddress = bridge.copy(address = "Isartorplatz 1, 80331 München")
        assertTrue(exporter.toKml(listOf(withAddress), "ShotPin").contains("<address>Isartorplatz 1, 80331 München</address>"))
        assertTrue(exporter.toCsv(listOf(withAddress)).contains(",\"Isartorplatz 1, 80331 München\",Landscape,"))
        assertTrue(!exporter.toKml(listOf(bridge), "ShotPin").contains("<address>"))

        val notesOnly = unnamed.copy(notes = "Only notes")
        assertTrue(exporter.toKml(listOf(notesOnly), "ShotPin").contains("<description>Only notes</description>"))
    }

    @Test
    fun longFirstLineIsShortenedForTheName() {
        val long = bridge.copy(description = "x".repeat(100))
        val name = exporter.name(long)
        assertEquals(60, name.length)
        assertTrue(name.endsWith("…"))
    }

    @Test
    fun xmlDropsControlCharacters() {
        assertEquals("ab\nc", SpotExporter.xml("a\u0001b\nc"))
    }
}
