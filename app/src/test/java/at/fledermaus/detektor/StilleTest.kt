package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Keine falschen Rufe bei Rauschen, Stille und Datenlücken (Durchsicht 2, Entscheidung 12).
 * Alle Signale sind künstlich (Modellwerte), mit festem Zufallskeim.
 */
class StilleTest {

    private fun gauss(z: Random, sigma: Double): Int =
        (sigma * sqrt(-2.0 * ln(1.0 - z.nextDouble())) * cos(2 * PI * z.nextDouble())).roundToInt()

    /** Spektrum → Rufanalyse wie in der App; liefert die Zahl der gefundenen Rufe. */
    private fun rufe(sekunden: Double, signal: (Long) -> Int): Int {
        var n = 0
        val analyse = Rufanalyse { n++ }
        val spektrum = Spektrum { analyse.spalte(it) }
        val block = ShortArray(Protokoll.WERTE_JE_BLOCK)
        val gesamt = (sekunden * Protokoll.ABTASTRATE).toLong()
        var t = 0L
        while (t < gesamt) {
            for (i in block.indices) { block[i] = signal(t).coerceIn(-32768, 32767).toShort(); t++ }
            spektrum.werte(block, block.size)
        }
        return n
    }

    @Test
    fun rauschenOhneLueckenGibtKeineRufe() {
        // Alter Code: bei Keim 2 rund 6 Fehlrufe in 120 s, jeder einspaltig knapp über 15 dB
        val z = Random(2)
        val n = rufe(300.0) { gauss(z, 20.0) }
        println("Rauschen 300 s: $n Rufe")
        assertEquals("falsche Rufe im reinen Rauschen", 0, n)
    }

    @Test
    fun nachLueckenKeineFalschenRufe() {
        // Alle 5 s gehen 10 Blöcke (13 ms) verloren, der Parser füllt sie mit Nullen. Alter Code: rund 230 Fehlrufe in 120 s,
        // weil der Rauschboden in der Lücke abfällt und das normale Rauschen danach wie ein Dauerton wirkt.
        val z = Random(555)
        val periode = 5L * Protokoll.ABTASTRATE
        val luecke = 10L * Protokoll.WERTE_JE_BLOCK
        val n = rufe(120.0) { t -> if (t > periode && t % periode < luecke) 0 else gauss(z, 20.0) }
        println("Lücken 120 s: $n Rufe")
        assertTrue("$n Fehlrufe nach Lücken", n <= 5)
    }

    /** Spalten direkt in die Analyse geben: Rauschboden 0 dB, ein einziger Bin um 50 kHz hebt sich ab. */
    private fun einzelneSpalte(ueberDb: Float): Int {
        var n = 0
        val analyse = Rufanalyse { n++ }
        val ruhe = FloatArray(Spektrum.BINS)
        val bin = (50_000 / Spektrum.HZ_JE_BIN).toInt()
        repeat(Rufanalyse.ANLAUF + 20) { analyse.spalte(ruhe) }
        val laut = FloatArray(Spektrum.BINS).also { it[bin] = ueberDb }
        analyse.spalte(laut)
        repeat(5) { analyse.spalte(ruhe) }
        return n
    }

    @Test
    fun einspaltigesLeisesEreignisIstKeinRuf() = assertEquals(0, einzelneSpalte(18f))

    @Test
    fun einspaltigesLautesEreignisIstEinRuf() = assertEquals(1, einzelneSpalte(30f))

    @Test
    fun einzelspalteAnDerGrenze() {
        assertEquals(0, einzelneSpalte(21.5f))
        assertEquals(1, einzelneSpalte(22.5f))
    }

    /** Spalten mit gleichem Pegel in allen Bins; auf Wunsch hebt sich ein Bin um 50 kHz ab. */
    private fun spalteMit(pegelDb: Float, binDb: Float? = null) =
        FloatArray(Spektrum.BINS) { pegelDb }.also { if (binDb != null) it[(50_000 / Spektrum.HZ_JE_BIN).toInt()] = binDb }

    @Test
    fun nachDauerhaftLeiseremPegelSindRufeWiederZuErkennen() {
        // Wind oder Verkehr hört auf: der Pegel fällt dauerhaft um 30 dB. Der Boden darf nicht für immer auf dem alten,
        // hohen Stand gehalten werden (STILLE_SPALTEN); sonst läge ein echter Ruf nie mehr über Boden + 15 dB.
        var n = 0
        val analyse = Rufanalyse { n++ }
        repeat(Rufanalyse.ANLAUF + 20) { analyse.spalte(spalteMit(0f)) }
        repeat(1000) { analyse.spalte(spalteMit(-30f)) }
        repeat(2) { analyse.spalte(spalteMit(-30f, -5f)) }
        repeat(5) { analyse.spalte(spalteMit(-30f)) }
        assertEquals("Ruf nach dauerhaft leiserem Pegel", 1, n)
    }

    /** Wie [einzelneSpalte], aber mit [spalten] lauten Spalten hintereinander; liefert die Rufe. */
    private fun ereignis(spalten: Int): List<Ruf> {
        val l = ArrayList<Ruf>()
        val analyse = Rufanalyse { l.add(it.letzterRuf) }
        repeat(Rufanalyse.ANLAUF + 20) { analyse.spalte(spalteMit(0f)) }
        repeat(spalten) { analyse.spalte(spalteMit(0f, 30f)) }
        repeat(5) { analyse.spalte(spalteMit(0f)) }
        return l
    }

    @Test
    fun ereignisVon60MillisekundenIstEinRufVon150KeinRuf() {
        assertEquals(1, ereignis(45).size)    // 45 Spalten ≈ 60 ms
        assertEquals(0, ereignis(112).size)   // 112 Spalten ≈ 150 ms: Überlänge (Insekt, Störer)
    }

    @Test
    fun startzeitImRufNachZehnStundenIstDieDoubleRechnung() {
        // Der Spaltenzähler steht nach rund 10 Stunden bei 27 Millionen. abschliessen() muss den Start aus dem Zähler
        // mit Double rechnen; über Float lägen die Zeiten nur noch auf 4-ms-Stufen (Abstände und Tastgrad des Wächters).
        val l = ArrayList<Ruf>()
        val analyse = Rufanalyse { l.add(it.letzterRuf) }
        val f = Rufanalyse::class.java.getDeclaredField("spalte").also { it.isAccessible = true }
        val a = Rufanalyse::class.java.getDeclaredField("anlauf").also { it.isAccessible = true }
        f.setLong(analyse, 27_000_001L)
        a.setInt(analyse, Rufanalyse.ANLAUF)
        repeat(20) { analyse.spalte(spalteMit(0f)) }
        repeat(2) { analyse.spalte(spalteMit(0f, 30f)) }   // erste laute Spalte = Spalte 27_000_022
        repeat(5) { analyse.spalte(spalteMit(0f)) }
        assertEquals(1, l.size)
        assertEquals(Rufanalyse.startMsVon(27_000_022L), l[0].startMs, 0.001)
    }
}
