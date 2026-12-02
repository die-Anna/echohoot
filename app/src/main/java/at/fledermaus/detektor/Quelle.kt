package at.fledermaus.detektor

/** Liefert 16-Bit-Abtastwerte mit 192 kHz aus einem eigenen Thread. */
interface Quelle {
    val name: String
    /** Kurzer Zustand für die Statuszeile. */
    fun zustand(): String
    /** [fehler] meldet einen Text oder nimmt mit null eine frühere Meldung der Quelle zurück. */
    fun starten(empfaenger: (ShortArray, Int) -> Unit, fehler: (String?) -> Unit)
    fun stoppen()
}

/**
 * Meldungen der Statuszeile, getrennt nach Herkunft: Eine Quelle, die „es kommen wieder Daten“ sagt, nimmt nur
 * ihre eigene Meldung zurück, nicht die des Tons oder der App. Gezeigt wird die jüngste, die noch gilt.
 * Meldungen der App laufen von selbst ab; die der Quelle und des Tons gelten, solange die Quelle läuft,
 * und werden beim Stoppen befristet ([befristen]).
 */
class Meldungen(private val uhrMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    enum class Von { QUELLE, TON, APP }

    private class Eintrag(val text: String, val nummer: Long, var bisMs: Long)

    private val eintraege = HashMap<Von, Eintrag>()
    private var zaehler = 0L

    /** [text] null nimmt nur die Meldung dieser Herkunft zurück. [dauerMs] null: gilt, bis sie zurückgenommen wird. */
    @Synchronized fun setzen(von: Von, text: String?, dauerMs: Long? = null) {
        if (text == null) {
            eintraege.remove(von)
        } else {
            eintraege[von] = Eintrag(text, ++zaehler, if (dauerMs == null) Long.MAX_VALUE else uhrMs() + dauerMs)
        }
    }

    /** Alle jetzt geltenden Meldungen laufen spätestens nach [dauerMs] ab. */
    @Synchronized fun befristen(dauerMs: Long) {
        val grenze = uhrMs() + dauerMs
        for (e in eintraege.values) if (e.bisMs > grenze) e.bisMs = grenze
    }

    @Synchronized fun leeren() = eintraege.clear()

    /** Die jüngste Meldung, die noch gilt, oder null. */
    @Synchronized fun aktuell(): String? {
        val jetzt = uhrMs()
        eintraege.values.removeAll { it.bisMs <= jetzt }
        return eintraege.values.maxByOrNull { it.nummer }?.text
    }
}
