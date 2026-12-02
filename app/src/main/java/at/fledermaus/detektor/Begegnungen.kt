package at.fledermaus.detektor

/** Eine Zeile im Log: eine Rufserie derselben Art. Zeiten in ms seit 1970. */
data class LogEintrag(
    val id: Long,
    val beginn: Long,
    val ende: Long,
    /** null = Art unklar */
    val art: String?,
    val latein: String?,
    val sicherheit: Float,
    val rufe: Int,
    /** typische Frequenz (Median der lautesten Frequenz je Ruf) in kHz */
    val kHz: Float,
    val breite: Double? = null,
    val laenge: Double? = null,
    val genauigkeitM: Float? = null,
    /** Dateiname der Aufnahme (im Ordner „aufnahmen“) oder null */
    val aufnahme: String? = null,
    /** gleichmäßige Pulsfolge (Heuschrecke, Gerät): keine Art, kein lateinischer Name, Sicherheit 0 */
    val pulsfolge: Boolean = false,
    /**
     * Wort zur Art ([Wortregel]: 2 = ziemlich sicher, 1 = wahrscheinlich, 0 = vielleicht);
     * null = keines (Art unklar, Pulsfolge, Eintrag aus einer älteren App-Fassung)
     */
    val stufe: Int? = null,
) {
    /** Das Wort zur [stufe] oder null, wenn es keines gibt (auch nie ohne Art). */
    fun wort(): String? = if (art == null) null else stufe?.let { Wortregel.wort(it) }

    /** Name der Art, „Pulsfolge“ oder, wenn beides nicht zutrifft, [unklar]. */
    fun artOder(unklar: String): String = art ?: if (pulsfolge) PULSFOLGE else unklar

    companion object {
        const val PULSFOLGE = "Pulsfolge"
    }
}

/** Was beim Beginn einer Begegnung dazukommt. */
data class Zusatz(
    val breite: Double? = null,
    val laenge: Double? = null,
    val genauigkeitM: Float? = null,
    val aufnahme: String? = null,
)

/**
 * Fasst einzelne Rufe zu Begegnungen zusammen. Jeder Ruf wird für sich bewertet
 * (die Anzeige mittelt über 3 s und hinkt bei einem Artwechsel nach, das wäre hier falsch).
 *
 * - Eine Begegnung endet nach [pauseMs] ohne Ruf.
 * - Passen [WECHSEL_RUFE] Rufe hintereinander zu einer anderen Art als der bisher führenden und
 *   bewertet jeder dieser Rufe die neue Art um mindestens [WECHSEL_VORSPRUNG] besser als die bisher
 *   führende, beginnt mit ihnen eine neue Begegnung.
 * - Art der Begegnung = höchste Summe der Bewertungen über alle Rufe; Sicherheit = ihr Anteil daran
 *   (nicht mehr angezeigt). Das Wort ([LogEintrag.stufe]) kommt aus [Wortregel], gerechnet über die Suchrufe
 *   (Beginn mindestens [Wortregel.SUCH_MS] nach dem Beginn des vorigen Rufs, auch über Begegnungsgrenzen
 *   hinweg und auch für Rufe unter dem Wächter); es gibt keines bei unklarer Art und bei Pulsfolgen.
 *   Unter [Rufanalyse.MIN_PASSUNG] im Schnitt je Ruf gilt die Art als unklar.
 *   Bei genau gleicher Summe gewinnt die Art, die in [Arten.alle] zuerst steht.
 * - Begegnungen ohne Art mit weniger als [MIN_RUFE_UNKLAR] Rufen sind meist Störungen und werden verworfen.
 * - Pulsfolgen ([Pulswaechter], Durchsicht 2, Entscheidung 14): Rufe unter dem Wächter bekommen keine
 *   Artbewertung, zählen aber als Rufe der Begegnung. Löst der Wächter neu aus, gelten die Rufe seines
 *   Fensters, die zur laufenden Begegnung gehören und noch nicht gesperrt waren, rückwirkend als gesperrt.
 *   Sind beim Abschluss mindestens die Hälfte der Rufe gesperrt, ist die Begegnung eine Pulsfolge: keine Art,
 *   Sicherheit 0, [LogEintrag.pulsfolge]. Eine Pulsfolge wird nie verworfen.
 *
 * Laufende Summen: Nur die letzten [WECHSEL_RUFE] Rufe stehen einzeln in einer kleinen Schlange,
 * ältere gehen in eine Summe je Art, in die Zahl der Rufe und in ein Histogramm der lautesten Frequenz
 * (für den Median). Der Aufwand je Ruf und der Speicher hängen damit nicht von der Länge der
 * Begegnung ab (vorher: Neuauswertung aller Rufe bei jedem Ruf, in einer Dauerlärm-Begegnung
 * quadratisch).
 *
 * Alle Methoden dürfen aus verschiedenen Threads aufgerufen werden.
 */
class Begegnungszaehler(
    private val pauseMs: Long = 10_000,
    private val begonnen: (id: Long) -> Zusatz,
    private val beendet: (LogEintrag) -> Unit,
    private val verworfen: (LogEintrag) -> Unit = {},
) {
    /** [bew] = Bewertung je Art in der Reihenfolge von [Arten.alle], [art] = Index der besten, wenn sie gut genug passt, sonst -1. */
    private class Einzelruf(val zeit: Long, val kHz: Float, val bew: FloatArray, val art: Int, val such: Boolean)

    /** Ein Ruf der letzten Sekunden für die rückwirkende Sperre: Beginn, Kennung der Begegnung, in der er gemeldet wurde, gesperrt ja/nein. */
    private class Fensterruf(val startMs: Double, val id: Long) {
        var gesperrt = false
    }

    private val arten = Arten.alle

    /** Rufe der letzten [Pulswaechter.FENSTER_MS], unabhängig davon, zu welcher Begegnung sie gehören */
    private val fenster = ArrayDeque<Fensterruf>()

    /** gesperrte Rufe der laufenden Begegnung */
    private var nGesperrt = 0

    /** die letzten Rufe einzeln */
    private val neu = ArrayDeque<Einzelruf>()

    /** alles davor: Summe der Bewertungen je Art, Zahl der Rufe, Zeit des letzten dieser Rufe, Histogramm der Frequenz */
    private val alt = FloatArray(arten.size)
    private var altN = 0
    private var altEnde = 0L
    private val hist = IntArray(HIST_KLASSEN)

    /** wie [alt], aber nur über die Suchrufe ([Wortregel.SUCH_MS]): Summe der Bewertungen und Zahl */
    private val alt25 = FloatArray(arten.size)
    private var altN25 = 0

    /** Beginn des vorigen Rufs, auch aus der vorigen Begegnung (und unter dem Wächter) */
    private var letzterStart = -1e9

    private var id = 0L
    private var beginn = 0L
    private var letzteZeit = 0L
    private var zusatz = Zusatz()

    private fun laeuft() = altN + neu.size > 0

    @Synchronized
    fun ruf(r: Ruf, jetzt: Long, urteil: Pulswaechter.Urteil = Pulswaechter.KEIN) {
        if (laeuft() && jetzt - letzteZeit > pauseMs) abschliessen(true)
        if (!laeuft()) beginnen(jetzt)

        // Pulsfolge: Löst der Wächter neu aus, gelten die Rufe seines Fensters aus der laufenden Begegnung
        // (nur die, die mit dieser Kennung gemeldet wurden, auch nach einem Artwechsel) rückwirkend als gesperrt
        val w = Fensterruf(r.startMs, id)
        fenster.addLast(w)
        while (fenster.first().startMs < r.startMs - Pulswaechter.FENSTER_MS) fenster.removeFirst()
        urteil.neuAbMs?.let { ab ->
            for (x in fenster) if (x !== w && x.startMs >= ab && x.id == id && !x.gesperrt) { x.gesperrt = true; nGesperrt++ }
        }
        if (urteil.gesperrt) { w.gesperrt = true; nGesperrt++ }

        // gesperrte Rufe bekommen keine Artbewertung
        val bew = FloatArray(arten.size)
        var art = -1
        if (!urteil.gesperrt) {
            for ((a, s) in Arten.bewerten(r)) bew[arten.indexOf(a)] = s
            var beste = 0
            for (i in bew.indices) if (bew[i] > bew[beste]) beste = i
            if (bew[beste] >= Rufanalyse.MIN_PASSUNG) art = beste
        }
        val such = r.startMs - letzterStart >= Wortregel.SUCH_MS
        letzterStart = r.startMs
        neu.addLast(Einzelruf(jetzt, r.fMaxEkHz, bew, art, such))
        letzteZeit = jetzt

        if (neu.size > WECHSEL_RUFE) {
            val a = neu.removeFirst()
            for (i in alt.indices) alt[i] += a.bew[i]
            altN++
            altEnde = a.zeit
            hist[klasse(a.kHz)]++
            if (a.such) { for (i in alt25.indices) alt25[i] += a.bew[i]; altN25++ }
        }

        // Artwechsel: die letzten Rufe passen alle zu einer anderen Art als die bisherigen
        // und bewerten sie jeder deutlich besser
        if (altN > 0) {
            val neueArt = neu.first().art
            val bisher = auswerten(alt, altN).first
            if (neueArt >= 0 && bisher >= 0 && neueArt != bisher &&
                neu.all { it.art == neueArt && it.bew[neueArt] - it.bew[bisher] >= WECHSEL_VORSPRUNG }
            ) {
                abschliessen(false)
                beginnen(neu.first().zeit)
            }
        }
    }

    /** Regelmäßig aufrufen, damit eine Begegnung auch ohne neuen Ruf endet. */
    @Synchronized
    fun pruefen(jetzt: Long) {
        if (laeuft() && jetzt - letzteZeit > pauseMs) abschliessen(true)
    }

    /** Laufende Begegnung sofort abschließen (Quelle gestoppt, App beendet). */
    @Synchronized
    fun beenden() {
        if (laeuft()) abschliessen(true)
        fenster.clear()   // eine neue Quelle zählt ihre Zeit wieder von null
        letzterStart = -1e9   // dann ist auch ihr erster Ruf wieder ein Suchruf
    }

    private fun beginnen(zeit: Long) {
        // eindeutige Kennung, auch wenn zwei Begegnungen in derselben Millisekunde beginnen
        id = maxOf(zeit, id + 1)
        beginn = zeit
        zusatz = begonnen(id)
    }

    /** Klasse im Histogramm: 0,1 kHz breit. */
    private fun klasse(kHz: Float) = (kHz * 10f + 0.5f).toInt().coerceIn(0, hist.size - 1)

    /** Median der lautesten Frequenz aus dem Histogramm, auf 0,1 kHz genau. */
    private fun median(n: Int): Float {
        var z = 0
        val ziel = n / 2
        for (b in hist.indices) {
            z += hist[b]
            if (z > ziel) return b / 10f
        }
        return 0f
    }

    /**
     * Führende Art (Index in [Arten.alle], -1 = unklar) und ihr Anteil an allen Bewertungen.
     * Bei genau gleicher höchster Summe gewinnt die Art, die in [Arten.alle] zuerst steht.
     */
    private fun auswerten(summe: FloatArray, n: Int): Pair<Int, Float> {
        if (n == 0) return -1 to 0f
        var gesamt = 0f
        var beste = 0
        for (i in summe.indices) {
            gesamt += summe[i]
            if (summe[i] > summe[beste]) beste = i
        }
        if (gesamt <= 0f || summe[beste] / n < Rufanalyse.MIN_PASSUNG) return -1 to 0f
        return beste to summe[beste] / gesamt
    }

    /**
     * Begegnung abschließen. [mitNeu] = die Rufe in der Schlange gehören noch dazu (Pause, Ende);
     * sonst (Artwechsel) bleiben sie für die neue Begegnung stehen.
     */
    private fun abschliessen(mitNeu: Boolean) {
        val summe = alt.copyOf()
        val summe25 = alt25.copyOf()
        var n = altN
        var n25 = altN25
        var ende = altEnde
        if (mitNeu) for (e in neu) {
            for (i in summe.indices) summe[i] += e.bew[i]
            n++
            ende = e.zeit
            hist[klasse(e.kHz)]++
            if (e.such) { for (i in summe25.indices) summe25[i] += e.bew[i]; n25++ }
        }
        var (art, sicherheit) = auswerten(summe, n)
        // Wort aus der Wortregel (vor dem Pulsfolge-Urteil, das die Art streicht)
        var stufe: Int? = null
        if (art >= 0) {
            var zweite = 0f
            for (i in summe.indices) if (i != art && summe[i] > zweite) zweite = summe[i]
            stufe = Wortregel.stufe(if (n25 > 0) summe25[art] / n25 else 0f, zweite / summe[art], n25)
        }
        val pulsfolge = nGesperrt * 2 >= n
        if (pulsfolge) { art = -1; sicherheit = 0f; stufe = null }
        val eintrag = LogEintrag(
            id = id,
            beginn = beginn,
            ende = ende,
            art = if (art >= 0) arten[art].name else null,
            latein = if (art >= 0) arten[art].latein else null,
            sicherheit = sicherheit,
            rufe = n,
            kHz = median(n),
            breite = zusatz.breite,
            laenge = zusatz.laenge,
            genauigkeitM = zusatz.genauigkeitM,
            aufnahme = zusatz.aufnahme,
            pulsfolge = pulsfolge,
            stufe = stufe,
        )
        alt.fill(0f)
        altN = 0
        alt25.fill(0f)
        altN25 = 0
        nGesperrt = 0
        hist.fill(0)
        if (mitNeu) neu.clear()
        // eine Pulsfolge wird nie verworfen, auch nicht mit weniger als MIN_RUFE_UNKLAR Rufen
        if (art < 0 && !pulsfolge && eintrag.rufe < MIN_RUFE_UNKLAR) verworfen(eintrag) else beendet(eintrag)
    }

    companion object {
        const val MIN_RUFE_UNKLAR = 3
        const val WECHSEL_RUFE = 4

        /**
         * Um so viel muss jeder der letzten [WECHSEL_RUFE] Rufe die neue Art besser bewerten als die
         * bisher führende, damit die Begegnung geteilt wird. Modellwerte der Durchsicht
         * (künstliche Signale, echter Code): 20 statt 141 Log-Zeilen in 24
         * Heuschrecken- und Geräte-Aufzeichnungen, Fledermaus-Szenen unverändert (10 von 10 mit einer Zeile).
         */
        const val WECHSEL_VORSPRUNG = 0.5f

        /** Klassen zu 0,1 kHz bis 120 kHz */
        private const val HIST_KLASSEN = 1200
    }
}
