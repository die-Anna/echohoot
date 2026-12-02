package at.fledermaus.detektor

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Erfundene, aber typische Rufe zum Ausprobieren ohne Pico. Spielt reihum je ein paar Sekunden:
 * Zwergfledermaus, Großer Abendsegler, Mausohr-Art.
 */
class DemoRufe(seed: Int = 42) {
    class Muster(
        val name: String,
        val dauerS: Double,
        val abstandS: Double,
        val amplitude: Double,
        /** Frequenz in Hz bei Zeit t (s) ab Rufbeginn */
        val frequenz: (Double) -> Double,
    )

    companion object {
        val ZWERG = Muster("Zwergfledermaus", 0.006, 0.095, 0.2) { t -> 46_000 + 24_000 * exp(-t / 0.0012) }
        val ABENDSEGLER = Muster("Großer Abendsegler", 0.018, 0.33, 0.25) { t -> 25_000 - 5_500 * t / 0.018 }
        val MYOTIS = Muster("Mausohr-Art", 0.0035, 0.075, 0.12) { t -> 85_000 - 57_000 * t / 0.0035 }
        val REIHE = listOf(ZWERG to 6.0, ABENDSEGLER to 5.0, MYOTIS to 4.0)
        val ZYKLUS = REIHE.sumOf { it.second }
    }

    private val fs = Protokoll.ABTASTRATE.toDouble()
    private val zufall = Random(seed)
    private var phase = 0.0

    /** Welches Muster gerade läuft (für die Statuszeile). */
    fun musterBei(tS: Double): Muster {
        var r = tS % ZYKLUS
        for ((m, d) in REIHE) {
            if (r < d) return m
            r -= d
        }
        return REIHE.last().first
    }

    /** Ein Abtastwert zur Zeit t (s), Bereich etwa −1…1. */
    fun wert(tS: Double, nurMuster: Muster? = null): Double {
        val m = nurMuster ?: musterBei(tS)
        var x = (zufall.nextDouble() - 0.5) * 0.0015
        val imRuf = tS % m.abstandS
        if (imRuf < m.dauerS) {
            phase += 2 * PI * m.frequenz(imRuf) / fs
            if (phase > 2 * PI) phase -= 2 * PI
            val u = imRuf / m.dauerS
            x += m.amplitude * exp(-((u - 0.4) * (u - 0.4)) / 0.15) * sin(phase)
        }
        return x
    }
}

class DemoQuelle : Quelle {
    override val name = "Demo"
    @Volatile private var laeuft = false
    @Volatile private var jetzt = 0.0
    private var thread: Thread? = null
    private val rufe = DemoRufe()

    override fun zustand() =
        if (laeuft) "Demo: erfundene Rufe, gerade ${rufe.musterBei(jetzt).name}" else "Demo aus"

    override fun starten(empfaenger: (ShortArray, Int) -> Unit, fehler: (String?) -> Unit) {
        if (laeuft) return
        laeuft = true
        thread = Thread({ schleife(empfaenger) }, "demo").also { it.start() }
    }

    override fun stoppen() {
        laeuft = false
        thread?.join(500)
        thread = null
    }

    private fun schleife(empfaenger: (ShortArray, Int) -> Unit) {
        val fs = Protokoll.ABTASTRATE
        val block = ShortArray(Protokoll.WERTE_JE_BLOCK)
        val start = System.nanoTime()
        var t = 0L
        while (laeuft) {
            for (i in block.indices) {
                val x = rufe.wert(t.toDouble() / fs)
                block[i] = (x.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                t++
            }
            jetzt = t.toDouble() / fs
            empfaenger(block, block.size)
            // im Echtzeittakt bleiben
            val soll = start + t * 1_000_000_000L / fs
            val warten = soll - System.nanoTime()
            if (warten > 2_000_000) Thread.sleep(warten / 1_000_000)
        }
    }
}
