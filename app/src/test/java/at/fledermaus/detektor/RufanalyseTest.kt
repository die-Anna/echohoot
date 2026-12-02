package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Nur das Grundrauschen der Demo, keine Rufe. */
private val STILLE = DemoRufe.Muster("Stille", 0.0, 1.0, 0.0) { 0.0 }

class RufanalyseTest {

    private class Lauf(muster: DemoRufe.Muster?, sekunden: Double, signal: ((Double) -> Double)? = null) {
        val rufe = ArrayList<Ruf>()
        var zuletzt: Erkennung? = null

        init {
            val analyse = Rufanalyse { e -> zuletzt = e; rufe.add(e.letzterRuf) }
            val spektrum = Spektrum { analyse.spalte(it) }
            val demo = DemoRufe()
            val fs = Protokoll.ABTASTRATE
            val n = (sekunden * fs).toInt()
            val block = ShortArray(Protokoll.WERTE_JE_BLOCK)
            var i = 0
            while (i < n) {
                for (k in block.indices) {
                    val t = (i + k).toDouble() / fs
                    // erst 0,3 s Ruhe, damit das Rauschen gelernt wird
                    val x = when {
                        t < 0.3 || (muster == null && signal == null) -> demo.wert(t, STILLE)
                        signal != null -> signal(t) + demo.wert(t, STILLE)
                        else -> demo.wert(t - 0.3, muster)
                    }
                    block[k] = (x.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                }
                spektrum.werte(block, block.size)
                i += block.size
            }
        }
    }

    private fun pruefen(muster: DemoRufe.Muster, erwartet: String, fMaxE: ClosedFloatingPointRange<Float>) {
        val l = Lauf(muster, 3.0)
        val e = l.zuletzt
        assertNotNull("keine Rufe erkannt", e)
        val r = l.rufe[l.rufe.size / 2]
        println("${muster.name}: ${l.rufe.size} Rufe, Beispiel $r -> ${e!!.art?.name} ${(e.sicherheit * 100).toInt()} %")
        assertTrue("fMaxE ${r.fMaxEkHz}", r.fMaxEkHz in fMaxE)
        assertTrue("Dauer ${r.dauerMs} statt ~${muster.dauerS * 1000}", kotlin.math.abs(r.dauerMs - muster.dauerS * 1000) < 3)
        assertEquals(erwartet, e.art?.name)
        val erwarteteRufe = (2.7 / muster.abstandS).toInt()
        assertTrue("${l.rufe.size} Rufe statt ~$erwarteteRufe", kotlin.math.abs(l.rufe.size - erwarteteRufe) <= 2)
    }

    @Test fun zwergfledermaus() = pruefen(DemoRufe.ZWERG, "Zwergfledermaus", 46f..51f)

    @Test fun abendsegler() = pruefen(DemoRufe.ABENDSEGLER, "Großer Abendsegler", 20f..24.5f)

    @Test fun mausohr() = pruefen(DemoRufe.MYOTIS, "Mausohr-Art", 30f..85f)

    @Test
    fun dauertonIstKeinRuf() {
        // Grille oder Störer: durchgehend 30 kHz
        val l = Lauf(null, 2.0) { t -> if (t > 0.3) 0.2 * sin(2 * PI * 30_000 * t) else 0.0 }
        assertNull(l.zuletzt)
    }

    @Test
    fun hcSr04ZaehltNichtAlsArt() {
        // 40 kHz, 8 Perioden = 0,2 ms Burst alle 60 ms: sehr kurz, fast keine Bandbreite
        val l = Lauf(null, 2.0) { t ->
            val r = (t - 0.3) % 0.06
            if (t > 0.3 && r < 0.0002) 0.3 * sin(2 * PI * 40_000 * t) else 0.0
        }
        assertTrue("HC-SR04 sollte als Ruf gefunden werden", l.rufe.isNotEmpty())
        val art = l.zuletzt?.art?.name
        println("HC-SR04: ${l.rufe.size} Ereignisse, Beispiel ${l.rufe.last()} -> $art")
        assertNull("HC-SR04 als $art erkannt", l.zuletzt?.art)
    }

    @Test
    fun dauerhaftLauterHintergrundSperrtDieErkennungNicht() {
        // Wind: ab 0,3 s breitbandiges Rauschen, rund 30 dB über der Stille; ab 3,5 s kommen Zwergfledermäuse dazu
        val zufall = kotlin.random.Random(7)
        val demo = DemoRufe()
        val l = Lauf(null, 6.0) { t ->
            if (t < 0.3) 0.0
            else (zufall.nextDouble() - 0.5) * 0.06 + (if (t > 3.5) demo.wert(t - 3.5, DemoRufe.ZWERG) else 0.0)
        }
        println("Hintergrund: ${l.rufe.size} Rufe")
        assertTrue("Rufe über dem Hintergrund nicht erkannt (${l.rufe.size})", l.rufe.size >= 10)
        assertTrue("erste Rufe vor dem Einsatz: ${l.rufe.first()}", l.rufe.any { it.fMaxEkHz in 45f..52f })
    }
}
