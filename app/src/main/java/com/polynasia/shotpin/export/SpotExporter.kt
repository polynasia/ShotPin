package com.polynasia.shotpin.export

import com.polynasia.shotpin.location.compassPoint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class ExportSpot(
    val description: String,
    val categoryName: String?,
    val colorArgb: Int,
    val latitude: Double,
    val longitude: Double,
    val createdAt: Long,
    val notes: String = "",
    val address: String? = null,
    val headingDegrees: Float? = null,
    val accuracyMeters: Float? = null,
)

enum class ExportFormat(val mimeType: String, val extension: String) {
    KML("application/vnd.google-earth.kml+xml", "kml"),
    CSV("text/csv", "csv"),
}

/**
 * Builds export files for Google My Maps / Google Earth. KML: one folder and one icon
 * style per category. CSV: one row per spot with a category column, which My Maps can use
 * for "Style by" and which survives every importer.
 */
class SpotExporter(
    private val uncategorizedName: String,
    private val timeZone: TimeZone = TimeZone.getDefault(),
) {
    fun export(spots: List<ExportSpot>, format: ExportFormat, title: String): String = when (format) {
        ExportFormat.KML -> toKml(spots, title)
        ExportFormat.CSV -> toCsv(spots)
    }

    fun toKml(spots: List<ExportSpot>, title: String): String = buildString {
        val groups = spots.groupBy { it.categoryName ?: uncategorizedName }.entries.toList()
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<kml xmlns="http://www.opengis.net/kml/2.2">""").append('\n')
        append("<Document>\n")
        append("  <name>").append(xml(title)).append("</name>\n")
        groups.forEachIndexed { index, (_, members) ->
            val color = members.first().colorArgb
            append("""  <Style id="cat$index"><IconStyle><color>""").append(kmlColor(color))
                .append("</color><Icon><href>").append(ICON).append("</href></Icon></IconStyle></Style>\n")
        }
        groups.forEachIndexed { index, (category, members) ->
            append("  <Folder>\n    <name>").append(xml(category)).append("</name>\n")
            members.forEach { spot ->
                append("    <Placemark>\n")
                append("      <name>").append(xml(name(spot))).append("</name>\n")
                // KML wants <address> before <description>.
                spot.address?.trim()?.takeIf { it.isNotEmpty() }?.let { address ->
                    append("      <address>").append(xml(address)).append("</address>\n")
                }
                append("      <description>").append(xml(fullText(spot))).append("</description>\n")
                append("      <TimeStamp><when>").append(isoTime(spot.createdAt)).append("</when></TimeStamp>\n")
                append("      <styleUrl>#cat").append(index).append("</styleUrl>\n")
                append("      <Point><coordinates>")
                    .append(number(spot.longitude)).append(',').append(number(spot.latitude))
                    .append("</coordinates></Point>\n")
                append("    </Placemark>\n")
            }
            append("  </Folder>\n")
        }
        append("</Document>\n</kml>\n")
    }

    fun toCsv(spots: List<ExportSpot>): String = buildString {
        append("Name,Description,Notes,Address,Category,Latitude,Longitude,Created,Direction,Accuracy (m)\r\n")
        spots.forEach { spot ->
            append(
                listOf(
                    name(spot),
                    spot.description.trim(),
                    spot.notes.trim(),
                    spot.address?.trim().orEmpty(),
                    spot.categoryName ?: uncategorizedName,
                    number(spot.latitude),
                    number(spot.longitude),
                    isoTime(spot.createdAt),
                    spot.headingDegrees?.let { "${compassPoint(it)} ${Math.round(it) % 360}" }.orEmpty(),
                    spot.accuracyMeters?.let { Math.round(it).toString() }.orEmpty(),
                ).joinToString(",") { csv(it) },
            ).append("\r\n")
        }
    }

    /** KML has one text field: the description, then the notes after a blank line. */
    private fun fullText(spot: ExportSpot): String =
        listOf(spot.description.trim(), spot.notes.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")

    /** First line of the description, shortened; the creation time when there is none. */
    fun name(spot: ExportSpot): String {
        val firstLine = spot.description.trim().lineSequence().firstOrNull().orEmpty().trim()
        return when {
            firstLine.isEmpty() -> "Spot " + localTime(spot.createdAt)
            firstLine.length > MAX_NAME -> firstLine.take(MAX_NAME - 1).trimEnd() + "…"
            else -> firstLine
        }
    }

    private fun isoTime(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(millis))

    private fun localTime(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = this@SpotExporter.timeZone }
            .format(Date(millis))

    companion object {
        private const val MAX_NAME = 60
        private const val ICON = "https://maps.google.com/mapfiles/kml/paddle/wht-blank.png"

        /** Locale-independent decimal with a dot, as KML and CSV importers expect. */
        fun number(value: Double): String = String.format(Locale.ROOT, "%.6f", value)

        /** KML colors are aabbggrr. */
        fun kmlColor(argb: Int): String {
            val a = (argb ushr 24) and 0xFF
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            return String.format(Locale.ROOT, "%02x%02x%02x%02x", a, b, g, r)
        }

        fun xml(text: String): String = buildString {
            text.forEach { c ->
                when (c) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> if (c >= ' ' || c == '\n' || c == '\t') append(c)
                }
            }
        }

        fun csv(field: String): String =
            if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + field.replace("\"", "\"\"") + "\""
            } else {
                field
            }
    }
}
