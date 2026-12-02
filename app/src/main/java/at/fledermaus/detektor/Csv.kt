package at.fledermaus.detektor

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * CSV für Excel/LibreOffice mit deutschen Einstellungen: Strichpunkt als Trenner, Dezimalkomma,
 * UTF-8 mit BOM (sonst zeigt Excel die Umlaute falsch).
 */
object Csv {
    private val zeit = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun erzeugen(eintraege: List<LogEintrag>, zone: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder("\uFEFF")
        sb.append("Beginn;Ende;Art;Latein;Sicherheit;Rufe;Frequenz kHz;Breite;Länge;Genauigkeit m;Aufnahme\r\n")
        for (e in eintraege.sortedBy { it.beginn }) {
            val felder = listOf(
                zeit.format(Instant.ofEpochMilli(e.beginn).atZone(zone)),
                zeit.format(Instant.ofEpochMilli(e.ende).atZone(zone)),
                e.artOder("unklar"),
                e.latein ?: "",
                // das Wort wie im Log („ziemlich sicher“, „wahrscheinlich“, „vielleicht“); leer bei unklarer Art,
                // Pulsfolge und Einträgen aus einer älteren App-Fassung
                if (e.pulsfolge) "" else e.wort() ?: "",
                e.rufe.toString(),
                zahl(e.kHz.toDouble(), 1),
                e.breite?.let { zahl(it, 6) } ?: "",
                e.laenge?.let { zahl(it, 6) } ?: "",
                e.genauigkeitM?.let { zahl(it.toDouble(), 0) } ?: "",
                e.aufnahme ?: "",
            )
            sb.append(felder.joinToString(";") { feld(it) }).append("\r\n")
        }
        return sb.toString()
    }

    private fun zahl(x: Double, stellen: Int) = String.format(Locale.GERMANY, "%.${stellen}f", x)

    private fun feld(s: String) =
        if (s.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
