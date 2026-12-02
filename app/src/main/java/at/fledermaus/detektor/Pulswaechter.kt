package at.fledermaus.detektor

/**
 * Tastgrad-Wächter: erkennt gleichmäßige, dichte Pulsfolgen (Heuschrecken, Geräte), die keine Fledermaus
 * sind (Durchsicht 2, Entscheidung 14). Er sieht jeden Ruf, auch wenn das Log aus ist, und läuft nur im
 * Daten-Thread; an die Anzeige geht nur das fertige [Urteil].
 *
 * Regel (genau wie im Versuchsprogramm der Durchsicht gemessen):
 * - Fenster = die Rufe der letzten [FENSTER_MS] nach [Ruf.startMs].
 * - Sind mindestens [MIN_RUFE] Rufe im Fenster, wird bei jedem [PRUEF_ALLE]. solchen Ruf geprüft (der Zähler
 *   läuft nur weiter, wenn das Fenster voll genug ist).
 * - Geprüft wird: Median von Rufdauer geteilt durch Abstand zum nächsten Ruf (Abstand mindestens 1 ms) mindestens
 *   [MIN_TASTGRAD], UND Median der lautesten Frequenz unter [MAX_KHZ], UND [regelmaessig] mindestens [MIN_REGELMASS].
 * - Trifft das zu, gilt der Wächter bis [NACHLAUF_MS] nach diesem Ruf (jede weitere erfüllte Prüfung verlängert),
 *   und die Rufe des Fensters gelten rückwirkend als Pulsfolge ([Urteil.neuAbMs]).
 * - Aktiv ist der Wächter für einen Ruf, wenn dessen Beginn nicht nach dem Ende der Geltung liegt.
 *
 * Modellwerte der Durchsicht (künstliche Signale, echter Code): 0 Auslösungen in 18 Fledermaus-Szenen;
 * bei der Zwitscherschrecke 28 statt 4222 Anzeigen mit Artnamen. Am Gerät nicht gemessen.
 * Abwehrgeräte mit wanderndem Ton bleiben unerkannt (hingenommen).
 */
class Pulswaechter {

    /**
     * Ergebnis für einen Ruf.
     * [gesperrt] = der Ruf liegt unter dem Wächter (keine Artbewertung).
     * [neuAbMs] = nur wenn der Wächter mit diesem Ruf neu (oder erneut) ausgelöst hat: Startzeit des ältesten
     * Rufs im Fenster; alle Rufe ab dieser Zeit gelten rückwirkend als Pulsfolge. Sonst null.
     */
    class Urteil(val gesperrt: Boolean, val neuAbMs: Double? = null)

    private class Eintrag(val startMs: Double, val dauerMs: Float, val kHz: Float)

    private val fenster = ArrayDeque<Eintrag>()
    private var gueltigBis = -1.0
    private var pruefzaehler = 0

    fun ruf(r: Ruf): Urteil {
        fenster.addLast(Eintrag(r.startMs, r.dauerMs, r.fMaxEkHz))
        while (fenster.first().startMs < r.startMs - FENSTER_MS) fenster.removeFirst()
        val k = fenster.size
        var neuAb: Double? = null
        if (k >= MIN_RUFE && ++pruefzaehler % PRUEF_ALLE == 0) {
            val abst = DoubleArray(k - 1) { fenster[it + 1].startMs - fenster[it].startMs }
            val verh = DoubleArray(k - 1) { fenster[it].dauerMs / maxOf(abst[it], 1.0) }.sorted()
            val f = fenster.map { it.kHz }.sorted()
            if (verh[verh.size / 2] >= MIN_TASTGRAD && f[f.size / 2] < MAX_KHZ && regelmaessig(abst) >= MIN_REGELMASS) {
                gueltigBis = r.startMs + NACHLAUF_MS
                neuAb = fenster.first().startMs
            }
        }
        return Urteil(r.startMs <= gueltigBis, neuAb)
    }

    companion object {
        const val FENSTER_MS = 5000.0
        const val NACHLAUF_MS = 3000.0
        const val MIN_RUFE = 25
        const val PRUEF_ALLE = 5
        const val MIN_TASTGRAD = 0.3
        const val MAX_KHZ = 60f
        const val MIN_REGELMASS = 0.8

        /** Kein Urteil: nicht gesperrt, nicht neu ausgelöst. */
        val KEIN = Urteil(false, null)

        /** Text der Anzeige, wenn der Wächter aktiv ist (Wortlaut wie im Beipackzettel). */
        const val TEXT_ANZEIGE = "Gleichmäßige Pulsfolge – vermutlich Heuschrecke oder Gerät"

        /** Anteil der Abstände in den zwei engsten Häufungen (je ±15 %, mindestens ±2 ms). */
        fun regelmaessig(abst: DoubleArray): Double {
            if (abst.size < 4) return 0.0
            val d = abst.sorted()
            val frei = BooleanArray(d.size) { true }
            var gesamt = 0
            repeat(2) {
                var besteZahl = 0
                var besteVon = 0
                var besteBis = 0
                // laufende Summe der noch freien Abstände: die Zahl in [i, j) ohne innere Schleife
                // (sonst wächst der Aufwand bei sehr vielen fast gleichen Abständen quadratisch)
                val freiBis = IntArray(d.size + 1)
                for (k in d.indices) freiBis[k + 1] = freiBis[k] + if (frei[k]) 1 else 0
                var j = 0
                for (i in d.indices) {
                    val ober = maxOf(d[i] * 1.32, d[i] + 4.0)
                    if (j < i) j = i
                    while (j < d.size && d[j] <= ober) j++
                    val zahl = freiBis[j] - freiBis[i]
                    if (zahl > besteZahl) { besteZahl = zahl; besteVon = i; besteBis = j }
                }
                for (k in besteVon until besteBis) frei[k] = false
                gesamt += besteZahl
            }
            return gesamt.toDouble() / d.size
        }
    }
}
