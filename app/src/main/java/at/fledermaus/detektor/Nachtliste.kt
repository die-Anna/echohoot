package at.fledermaus.detektor

import java.time.LocalDate
import java.time.ZoneId

/**
 * Welche Arten in dieser Nacht schon dabei waren, mit Anzahl der Rufe.
 * Eine Nacht reicht von 12:00 bis 12:00 Ortszeit (dieselbe Einteilung wie im Log, [LogActivity.nachtVon]);
 * mit Beginn einer neuen Nacht fängt die Liste von vorn an.
 * Lässt sich als Text ablegen, damit sie ein Neuerstellen der Seite übersteht.
 */
class Nachtliste(private val zone: ZoneId = ZoneId.systemDefault()) {
    private var nacht: LocalDate? = null
    private val arten = LinkedHashMap<String, Int>()

    /** Einen Ruf der Art [art] zum Zeitpunkt [jetztMs] zählen. */
    @Synchronized
    fun zaehlen(art: String, jetztMs: Long) {
        pruefen(jetztMs)
        arten[art] = (arten[art] ?: 0) + 1
    }

    /** Arten der Nacht, in der [jetztMs] liegt (leer, wenn die gespeicherte Nacht schon vorbei ist). */
    @Synchronized
    fun aktuell(jetztMs: Long): Map<String, Int> {
        pruefen(jetztMs)
        return LinkedHashMap(arten)
    }

    private fun pruefen(jetztMs: Long) {
        val n = LogActivity.nachtVon(jetztMs, zone)
        if (n != nacht) {
            nacht = n
            arten.clear()
        }
    }

    /** „2026-11-19“ in der ersten Zeile, dann je Art eine Zeile „Anzahl TAB Name“. */
    @Synchronized
    fun speichern(): String {
        val n = nacht ?: return ""
        return n.toString() + arten.entries.joinToString("") { "\n${it.value}\t${it.key}" }
    }

    @Synchronized
    fun laden(text: String?) {
        nacht = null
        arten.clear()
        if (text.isNullOrEmpty()) return
        val zeilen = text.split('\n')
        nacht = try { LocalDate.parse(zeilen[0]) } catch (_: Exception) { return }
        for (z in zeilen.drop(1)) {
            val teile = z.split('\t', limit = 2)
            val anzahl = teile.getOrNull(0)?.toIntOrNull() ?: continue
            val name = teile.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: continue
            arten[name] = anzahl
        }
    }

    companion object {
        /**
         * Die Zeile „Bisher: Zwergfledermaus (312 Rufe), Mausohr-Art (1 Ruf)“ (leer bei leerer Liste); zwischen Zahl und „Ruf“
         * steht ein geschütztes Leerzeichen. Gezählt wird je Ruf, den die Anzeige mit dieser Art gezeigt hat; das Log zählt Begegnungen.
         */
        fun bisherText(liste: Map<String, Int>): String =
            if (liste.isEmpty()) "" else "Bisher: " + liste.entries.joinToString(", ") {
                "${it.key} (${it.value}\u00A0${if (it.value == 1) "Ruf" else "Rufe"})"
            }
    }
}
