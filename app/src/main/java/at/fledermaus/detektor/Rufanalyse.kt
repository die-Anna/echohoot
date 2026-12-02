package at.fledermaus.detektor

/**
 * Ein vermessener Ruf. Zeiten in ms ab Start der Analyse.
 * [startMs] ist ein Double: Ein Float löst nach rund 4,7 Stunden Laufzeit nur noch 2 ms auf, nach gut 9 Stunden 4 ms,
 * und Abstände und Tastgrad ([Pulswaechter]) würden in einer langen Nacht ungenau.
 */
data class Ruf(
    val startMs: Double,
    val dauerMs: Float,
    val fStartKHz: Float,
    val fEndeKHz: Float,
    val fMaxEkHz: Float,
    val bandbreiteKHz: Float,
    val pegelDb: Float,
)

/**
 * Was die App anzeigt: wahrscheinlichste Art der letzten Sekunden.
 * [sicherheit] ist der Anteil der Art an allen Bewertungen im Fenster und wird nicht mehr angezeigt;
 * angezeigt wird das Wort zur [stufe] (siehe [Wortregel]; null, wenn keine Art gezeigt wird).
 */
data class Erkennung(
    val art: Art?,
    val sicherheit: Float,
    val rufe: Int,
    val letzterRuf: Ruf,
    val stufe: Int? = null,
)

/**
 * Findet Rufe in den Spektrogramm-Spalten, vermisst sie und ordnet sie einer Art zu.
 *
 * - Grundrauschen je Frequenz wird laufend gemittelt (nur in ruhigen Spalten). Wird ein Ereignis wegen
 *   Überlänge verworfen (Wind, Grillen, Dauerstörer), gilt sein mittlerer Pegel als neues Grundrauschen,
 *   damit ein dauerhaft lauter Hintergrund die Erkennung nicht für immer sperrt.
 * - Eine Spalte ist „laut“, wenn irgendwo zwischen 15 und 95 kHz [SCHWELLE_DB] über dem Rauschen liegt.
 * - Bei plötzlicher Stille (Spalte im Mittel mehr als [STILLE_DB] unter dem Boden, etwa eine mit Nullen gefüllte
 *   Lücke im Datenstrom) bleibt das Grundrauschen bis zu [STILLE_SPALTEN] Spalten in Folge unverändert; sonst
 *   würde das normale Rauschen nach der Lücke als Ruf erkannt.
 * - Aufeinanderfolgende laute Spalten (eine Lücke erlaubt) bilden einen Ruf. Ein Ereignis mit nur einer lauten
 *   Spalte zählt nur, wenn sie mindestens [EINZEL_DB] über dem Rauschen liegt ([MIN_SPALTEN]).
 * - Je Ruf: Frequenz der lautesten Spalte (fMaxE), Start-/Endfrequenz, Dauer, Bandbreite.
 * - Die Art wird über alle Rufe der letzten [FENSTER_MS] bestimmt (Summe der Bewertungen; bei genau gleicher Summe
 *   gewinnt die Art, die in [Arten.alle] zuerst steht, wie im [Begegnungszaehler]). Dazu das Wort aus [Wortregel].
 */
class Rufanalyse(private val ergebnis: (Erkennung) -> Unit) {

    private val msJeSpalte = Spektrum.HOP * 1000f / Protokoll.ABTASTRATE
    private val vonBin = (15_000 / Spektrum.HZ_JE_BIN).toInt()
    private val bisBin = minOf((95_000 / Spektrum.HZ_JE_BIN).toInt(), Spektrum.BINS - 2)

    private val rauschen = FloatArray(Spektrum.BINS)
    private var anlauf = 0
    private var spalte = 0L
    private var sperre = 0   // Spalten in Folge, in denen der Rauschboden wegen Stille gehalten wurde

    // laufender Ruf
    private var imRuf = false
    private var lueckeSpalten = 0
    private val spitzen = ArrayList<Float>()   // kHz je Spalte
    private val unten = ArrayList<Float>()     // tiefste belegte Frequenz je Spalte
    private val oben = ArrayList<Float>()      // höchste belegte Frequenz je Spalte
    private val ueber = ArrayList<Float>()     // dB über Rauschen je Spalte
    private var rufStart = 0L
    private val ereignisSumme = FloatArray(Spektrum.BINS)   // Summe der dB-Werte aller lauten Spalten des Ereignisses

    /** Ein Ruf im Fenster: Bewertung je Art (Reihenfolge von [Arten.alle]) und ob er ein Suchruf ist ([Wortregel.SUCH_MS]). */
    private class Fensterruf(val ruf: Ruf, val bew: FloatArray, val such: Boolean)

    private val arten = Arten.alle
    private val letzte = ArrayDeque<Fensterruf>()
    /** Beginn des vorigen gemeldeten Rufs (bleibt auch stehen, wenn der Ruf aus dem Fenster fällt) */
    private var vorigerStart = -1e9

    fun spalte(db: FloatArray) {
        spalte++
        if (anlauf < ANLAUF) {
            for (k in rauschen.indices) rauschen[k] += db[k] / ANLAUF
            anlauf++
            return
        }

        var maxUeber = -1e9f
        var maxBin = 0
        for (k in vonBin..bisBin) {
            val u = db[k] - rauschen[k]
            if (u > maxUeber) { maxUeber = u; maxBin = k }
        }

        if (maxUeber > SCHWELLE_DB) {
            if (!imRuf) {
                imRuf = true
                rufStart = spalte
                spitzen.clear(); ueber.clear(); unten.clear(); oben.clear()
                ereignisSumme.fill(0f)
            }
            lueckeSpalten = 0
            for (k in ereignisSumme.indices) ereignisSumme[k] += db[k]
            spitzen.add(spitzeKHz(db, maxBin))
            ueber.add(maxUeber)
            belegung(db, maxBin, maxUeber)
        } else {
            if (imRuf && ++lueckeSpalten > 1) {
                imRuf = false
                abschliessen()
            }
            // Rauschen nur in ruhigen Spalten nachführen, aber nicht in plötzlicher Stille: Eine Spalte, die im
            // Mittel um mehr als STILLE_DB unter dem Boden liegt, ist keine echte Ruhe, sondern meist eine mit
            // Nullen gefüllte Lücke im Datenstrom. Würde der Boden dort absinken, ginge das normale Rauschen
            // danach als Ruf durch. Der Boden wird deshalb gehalten, höchstens STILLE_SPALTEN Spalten in Folge
            // (dann ist es ein echter Pegelsprung nach unten, und er wird nachgeführt).
            if (!imRuf) {
                var m = 0f
                for (k in vonBin..bisBin) m += db[k] - rauschen[k]
                m /= (bisBin - vonBin + 1)
                if (m > STILLE_DB || ++sperre > STILLE_SPALTEN) {
                    if (m > STILLE_DB) sperre = 0
                    for (k in rauschen.indices) rauschen[k] += 0.02f * (db[k] - rauschen[k])
                }
            }
        }

        // überlange Ereignisse (Grillen, Störer) nicht als Ruf werten
        if (imRuf && spitzen.size * msJeSpalte > MAX_DAUER_MS) {
            // der Pegel war so lange so hoch: das ist jetzt der Hintergrund
            val n = spitzen.size
            for (k in rauschen.indices) rauschen[k] = ereignisSumme[k] / n
            imRuf = false
            lueckeSpalten = 0
            spitzen.clear(); ueber.clear(); unten.clear(); oben.clear()
        }
    }

    /**
     * Bei steilen Sweeps verteilt sich ein Ruf innerhalb einer Spalte über viele Frequenzen.
     * Belegt = zusammenhängend um das Maximum, höchstens [BELEGT_DB] darunter und über der Schwelle.
     */
    private fun belegung(db: FloatArray, maxBin: Int, maxUeber: Float) {
        val grenze = maxOf(maxUeber - BELEGT_DB, SCHWELLE_DB / 2)
        var lo = maxBin
        while (lo > vonBin && db[lo - 1] - rauschen[lo - 1] > grenze) lo--
        var hi = maxBin
        while (hi < bisBin && db[hi + 1] - rauschen[hi + 1] > grenze) hi++
        unten.add(lo * Spektrum.HZ_JE_BIN / 1000f)
        oben.add(hi * Spektrum.HZ_JE_BIN / 1000f)
    }

    /** Parabel durch die drei Werte um das Maximum für eine feinere Frequenz. */
    private fun spitzeKHz(db: FloatArray, k: Int): Float {
        val a = db[k - 1]; val b = db[k]; val c = db[k + 1]
        val nenner = a - 2 * b + c
        val d = if (nenner != 0f) (0.5f * (a - c) / nenner).coerceIn(-0.5f, 0.5f) else 0f
        return (k + d) * Spektrum.HZ_JE_BIN / 1000f
    }

    private fun abschliessen() {
        val n = spitzen.size
        if (n < 1) return
        // Ein einzelner knapp über der Schwelle liegender Ausreißer ist Rauschen, kein Ruf
        if (n < MIN_SPALTEN && ueber.max() < EINZEL_DB) return
        // Spalten am Rand mit wenig Pegel verfälschen Start/Ende; es zählen die Spalten über SCHWELLE_DB + 6,
        // bei leisen Rufen aber nur die bis GUT_REL unter der lautesten (sonst bestimmen wenige Spalten um den Gipfel
        // Start, Ende und Bandbreite, und die Art kippt)
        val gutAb = minOf(SCHWELLE_DB + 6, ueber.max() - GUT_REL)
        val gut = (0 until n).filter { ueber[it] > gutAb }.ifEmpty { (0 until n).toList() }
        val laut = (0 until n).maxBy { ueber[it] }
        // Breite des Hann-Fensters verlängert jeden Ruf scheinbar um (N − HOP) Werte
        val fensterMs = (Spektrum.N - Spektrum.HOP) * 1000f / Protokoll.ABTASTRATE
        val hoch = gut.maxOf { oben[it] }
        val tief = gut.minOf { unten[it] }
        val ruf = Ruf(
            startMs = startMsVon(rufStart),
            dauerMs = maxOf(n * msJeSpalte - fensterMs, msJeSpalte),
            fStartKHz = maxOf(spitzen[gut.first()], oben[gut.first()]),
            fEndeKHz = minOf(spitzen[gut.last()], unten[gut.last()] + RANDKORREKTUR_KHZ),
            fMaxEkHz = spitzen[laut],
            bandbreiteKHz = maxOf(hoch - tief - 2 * RANDKORREKTUR_KHZ, 0f),
            pegelDb = ueber[laut],
        )
        melden(ruf)
    }

    /** Nur für Tests sichtbar: einen fertig vermessenen Ruf melden (sonst kommt er aus [abschliessen]). */
    internal fun melden(ruf: Ruf) {
        val such = ruf.startMs - vorigerStart >= Wortregel.SUCH_MS
        vorigerStart = ruf.startMs
        val bew = FloatArray(arten.size)
        for ((a, s) in Arten.bewerten(ruf)) bew[arten.indexOf(a)] = s
        letzte.addLast(Fensterruf(ruf, bew, such))
        while (letzte.isNotEmpty() && ruf.startMs - letzte.first().ruf.startMs > FENSTER_MS) letzte.removeFirst()

        val summe = FloatArray(arten.size)
        for (f in letzte) for (i in summe.indices) summe[i] += f.bew[i]
        var gesamt = 0f
        var beste = 0
        for (i in summe.indices) {
            gesamt += summe[i]
            if (summe[i] > summe[beste]) beste = i   // bei genau gleicher Summe die frühere Art der Liste
        }
        if (gesamt <= 0f || summe[beste] / letzte.size < MIN_PASSUNG) {
            ergebnis(Erkennung(null, 0f, letzte.size, ruf))
            return
        }
        // Wort: Passung der Suchrufe, Abstand zur zweitbesten Art über alle Rufe
        var s25 = 0f
        var n25 = 0
        for (f in letzte) if (f.such) { s25 += f.bew[beste]; n25++ }
        var zweite = 0f
        for (i in summe.indices) if (i != beste && summe[i] > zweite) zweite = summe[i]
        val stufe = Wortregel.stufe(if (n25 > 0) s25 / n25 else 0f, zweite / summe[beste], n25)
        ergebnis(Erkennung(arten[beste], summe[beste] / gesamt, letzte.size, ruf, stufe))
    }

    companion object {
        /** Beginn der Spalte [spalte] in ms ab Start der Analyse, exakt aus dem Spaltenzähler gerechnet (Double). */
        fun startMsVon(spalte: Long): Double = spalte * Spektrum.HOP * 1000.0 / Protokoll.ABTASTRATE

        const val SCHWELLE_DB = 15f
        /**
         * Ein Ereignis zählt nur als Ruf, wenn es mindestens MIN_SPALTEN laute Spalten hat oder seine lauteste
         * Spalte mindestens EINZEL_DB über dem Rauschen liegt. Reines Rauschen überschreitet die Schwelle von
         * 15 dB alle paar Minuten für eine einzige Spalte (Modellwerte der Durchsicht 2, künstliche Signale, echter
         * Code: 0,3 bis 1,5 Fehlrufe je Minute, alle einspaltig); mit dieser Regel 0 in 60 Minuten.
         */
        const val MIN_SPALTEN = 2
        const val EINZEL_DB = 22f
        /**
         * Rauschboden halten bei plötzlicher Stille: mittlere Abweichung der Spalte vom Boden unter STILLE_DB
         * (mehr als 15 dB leiser) für höchstens STILLE_SPALTEN Spalten in Folge (Modellwerte der Durchsicht 2,
         * künstliche Signale, echter Code: Lücken von 10 Blöcken alle 5 s ergaben 1097 Fehlrufe in 10 Minuten, mit
         * Halten des Bodens allein rund 1,2 je Minute).
         */
        const val STILLE_DB = -15f
        const val STILLE_SPALTEN = 200
        /**
         * Eine Spalte gilt beim Vermessen als gut, wenn sie über min(SCHWELLE_DB + 6, lauteste Spalte − GUT_REL) liegt.
         * Bei einem leisen Ruf (lauteste Spalte unter 33 dB über dem Rauschen) zählten nach der alten Regel nur die
         * wenigen Spalten um den Gipfel; die Vermessung wurde schief, und die Art kippte zu einer falschen. Modellwerte
         * der Durchsicht (künstliche Signale, echter Code, Rufe von 35 bis 400 LSB): 91,9 statt 80,5 Prozent richtig,
         * 0,0 statt 8,1 Prozent falsche Art. Am Gerät nicht gemessen.
         */
        const val GUT_REL = 12f
        const val BELEGT_DB = 12f
        /** Hauptkeule des Hann-Fensters: belegte Ränder sind um etwa 1,5 Bins zu weit. */
        const val RANDKORREKTUR_KHZ = 1.5f * Spektrum.HZ_JE_BIN / 1000f
        const val ANLAUF = 40
        const val FENSTER_MS = 3000f
        const val MAX_DAUER_MS = 90f
        /** Mittlere Passung je Ruf, darunter: „unbekannt“. */
        const val MIN_PASSUNG = 0.3f
    }
}
