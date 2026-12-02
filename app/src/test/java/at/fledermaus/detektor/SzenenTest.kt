package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Kurze Modell-Szenen über die ganze Kette (künstliches Signal, Spektrum, Rufanalyse, Begegnungszähler) und die
 * Vermessung relativ zum lautesten Punkt (Durchsicht 2, Entscheidung 15). Alle Signale sind erfunden (Modellwerte).
 */
class SzenenTest {

    private fun gauss(z: Random, sigma: Double): Double =
        sigma * sqrt(-2.0 * ln(1.0 - z.nextDouble())) * cos(2 * PI * z.nextDouble())

    /** Ein Ruf des Musters mit glockenförmiger Hüllkurve; [mitte] = wo in der Dauer (0 bis 1) er am lautesten ist. */
    private fun ruf(tS: Double, m: DemoRufe.Muster, amplLsb: Double, phase: DoubleArray, mitte: Double): Double {
        val imRuf = tS % m.abstandS
        if (imRuf >= m.dauerS) return 0.0
        phase[0] += 2 * PI * m.frequenz(imRuf) / Protokoll.ABTASTRATE
        if (phase[0] > 2 * PI) phase[0] -= 2 * PI
        val u = imRuf / m.dauerS
        return amplLsb * exp(-((u - mitte) * (u - mitte)) / 0.15) * sin(phase[0])
    }

    private class Szene(val anzeige: List<Erkennung>, val log: List<LogEintrag>)

    /**
     * 0,3 s Rauschen (σ = 20 LSB), dann Rufe bis [sekunden] insgesamt; Rufanalyse und Begegnungszähler bekommen
     * dieselben Rufe wie in der App, der Zähler mit simulierter Uhr.
     */
    private fun szene(sekunden: Double, m: DemoRufe.Muster, amplLsb: Double, mitte: Double, keim: Int): Szene {
        val z = Random(keim)
        val phase = DoubleArray(1)
        val start = 1_800_000_000_000L
        var jetzt = start
        val anzeige = ArrayList<Erkennung>()
        val log = ArrayList<LogEintrag>()
        val zaehler = Begegnungszaehler(begonnen = { Zusatz() }, beendet = { log.add(it) }, verworfen = { log.add(it) })
        val analyse = Rufanalyse { e ->
            anzeige.add(e)
            zaehler.ruf(e.letzterRuf, jetzt)
        }
        val spektrum = Spektrum { analyse.spalte(it) }
        val fs = Protokoll.ABTASTRATE
        val block = ShortArray(Protokoll.WERTE_JE_BLOCK)
        val gesamt = (sekunden * fs).toLong()
        var t = 0L
        while (t < gesamt) {
            for (i in block.indices) {
                val s = t.toDouble() / fs
                val x = gauss(z, 20.0) + if (s < 0.3) 0.0 else ruf(s - 0.3, m, amplLsb, phase, mitte)
                block[i] = x.roundToInt().coerceIn(-32768, 32767).toShort()
                t++
            }
            jetzt = start + t * 1000 / fs
            spektrum.werte(block, block.size)
        }
        zaehler.beenden()
        return Szene(anzeige, log)
    }

    /** Alle Anzeigen mit Art nennen dieselbe Art, und das Wort am Ende der Szene ist im Log dasselbe. */
    private fun pruefen(s: Szene, art: String, wort: Int) {
        assertTrue("zu wenige Rufe: ${s.anzeige.size}", s.anzeige.size >= 15)
        val arten = s.anzeige.mapNotNull { it.art?.name }.toSet()
        assertEquals("Arten in der Anzeige", setOf(art), arten)
        assertEquals("Zeilen im Log", 1, s.log.size)
        assertEquals(art, s.log[0].art)
        // die Szene ist kürzer als das Fenster der Anzeige (3 s): beide rechnen über dieselben Rufe
        val letzte = s.anzeige.last()
        assertEquals("Wort in der Anzeige", wort, letzte.stufe)
        assertEquals("Wort im Log", wort, s.log[0].stufe)
    }

    @Test
    fun zwergfledermausLaut() {
        val s = szene(2.9, DemoRufe.ZWERG, 200.0, 0.4, 11)
        println("Zwerg 200 LSB: ${s.anzeige.size} Rufe, Wort ${s.anzeige.last().stufe}, Log ${s.log.map { it.art to it.stufe }}")
        pruefen(s, "Zwergfledermaus", Wortregel.ZIEMLICH_SICHER)
    }

    @Test
    fun abendseglerLaut() {
        val s = szene(2.9, DemoRufe.ABENDSEGLER, 200.0, 0.4, 12)
        println("Abendsegler 200 LSB: ${s.anzeige.size} Rufe, Wort ${s.anzeige.last().stufe}, Log ${s.log.map { it.art to it.stufe }}")
        assertTrue("Rufe: ${s.anzeige.size}", s.anzeige.size >= 5)
        assertEquals(setOf("Großer Abendsegler"), s.anzeige.mapNotNull { it.art?.name }.toSet())
        assertEquals("Großer Abendsegler", s.log.single().art)
        assertEquals(s.anzeige.last().stufe, s.log.single().stufe)
    }

    @Test
    fun steilerRufMitLeisenRaendernBleibtEinMausohr() {
        // Steiler Sweep 80 → 30 kHz in 4 ms, am lautesten bei etwa 45 kHz (ähnlich Wasserfledermaus), nur 100 LSB
        // (rund 24 dB über dem Rauschen). Nach der alten Regel (nur Spalten über 21 dB) galten wenige Spalten um den
        // Gipfel als gut, die Vermessung kippte, und fast jeder Ruf bekam eine falsche Art (Modellwerte der Durchsicht:
        // 0 Prozent richtig, 96 Prozent falsche Art); relativ zum lautesten Punkt sind es 100 Prozent richtig.
        val wasser = DemoRufe.Muster("Mausohr-Art", 0.004, 0.08, 0.1) { t -> 80_000 - 50_000 * t / 0.004 }
        val s = szene(2.9, wasser, 100.0, 0.7, 31)
        val mitArt = s.anzeige.count { it.art != null }
        val richtig = s.anzeige.count { it.art?.name == "Mausohr-Art" }
        println("Mausohr 100 LSB: ${s.anzeige.size} Rufe, mit Art $mitArt, richtig $richtig, Log ${s.log.map { it.art to it.stufe }}")
        assertTrue("zu wenige Rufe: ${s.anzeige.size}", s.anzeige.size >= 15)
        assertEquals("falsche Art in der Anzeige", mitArt, richtig)
        assertTrue("zu selten mit Art: $mitArt von ${s.anzeige.size}", mitArt >= s.anzeige.size * 9 / 10)
        assertEquals("Mausohr-Art", s.log.single().art)
    }

    // ---- die Regel für „gute“ Spalten direkt an künstlichen Spalten ----

    /** Spalten mit je einem einzigen belegten Bin (Frequenz, dB über dem Rauschboden 0), danach Ruhe; gibt den Ruf zurück. */
    private fun vermessen(spalten: List<Pair<Float, Float>>): Ruf {
        var ruf: Ruf? = null
        val analyse = Rufanalyse { ruf = it.letzterRuf }
        val ruhe = FloatArray(Spektrum.BINS)
        repeat(Rufanalyse.ANLAUF + 20) { analyse.spalte(ruhe) }
        for ((kHz, db) in spalten) {
            val sp = FloatArray(Spektrum.BINS)
            sp[(kHz * 1000f / Spektrum.HZ_JE_BIN).roundToInt()] = db
            analyse.spalte(sp)
        }
        repeat(5) { analyse.spalte(ruhe) }
        return ruf!!
    }

    @Test
    fun leiseRaenderEinesLeisenRufsZaehlenBeimVermessen() {
        // Leiser Ruf: lauteste Spalte 24 dB, die Ränder 16 bis 20 dB. Alte Regel (nur über 21 dB): nur die zwei lautesten
        // Spalten, also Start 51 und Ende 48 kHz. Relativ zum lautesten Punkt (über 12 dB) zählen alle acht Spalten.
        val pegel = listOf(16f, 18f, 20f, 24f, 23f, 20f, 18f, 16f)
        val r = vermessen(pegel.mapIndexed { i, db -> (60f - 3f * i) to db })
        println("Vermessung: $r")
        assertTrue("Startfrequenz ${r.fStartKHz}", r.fStartKHz > 58f)
        assertTrue("Endfrequenz ${r.fEndeKHz}", r.fEndeKHz < 41f)
        assertTrue("Bandbreite ${r.bandbreiteKHz}", r.bandbreiteKHz > 15f)
    }

    @Test
    fun lauterRufBehaeltDieAlteGrenze() {
        // Lauteste Spalte 50 dB: gutAb = min(21, 38) = 21; Ränder von 16 bis 20 dB bleiben draußen wie bisher
        val pegel = listOf(16f, 18f, 20f, 50f, 45f, 20f, 18f, 16f)
        val r = vermessen(pegel.mapIndexed { i, db -> (60f - 3f * i) to db })
        println("Vermessung laut: $r")
        assertNotNull(r)
        assertTrue("Startfrequenz ${r.fStartKHz}", r.fStartKHz < 52f)
        assertTrue("Endfrequenz ${r.fEndeKHz}", r.fEndeKHz > 47f)
    }
}
