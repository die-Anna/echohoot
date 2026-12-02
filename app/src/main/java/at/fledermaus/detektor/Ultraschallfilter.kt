package at.fledermaus.detektor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

/**
 * Hochpass bei 15 kHz ([GRENZE_HZ]), Butterworth 24. Ordnung als zwölf Biquads. Alles, was die App hörbar macht oder
 * speichert (Echtzeit, Zeitlupe, Aufnahme im Log), läuft vorher hier durch; nur das laufende Bild und die
 * Ruferkennung bekommen die ungefilterten Werte.
 *
 * Die Flanke ist steil, aber keine Wand. Es bleiben bei 15 kHz 71 % (−3 dB), bei 14 kHz 18 % (−15 dB), bei 13 kHz
 * 3 % (−31 dB), bei 12 kHz 0,4 % (−48 dB) und bei 10 kHz und darunter praktisch nichts (unter −85 dB). Was Sprache
 * verständlich macht, liegt weit darunter; nur von scharfen Zischlauten kann knapp unter der Grenze ein leiser Rest
 * bleiben. Ab 16 kHz geht praktisch alles durch (höchstens 0,2 dB weniger), also auch der Große Abendsegler, der ab etwa
 * 17 kHz ruft.
 *
 * Nicht für mehrere Threads: je Quelle ein eigener Filter.
 */
class Ultraschallfilter(fs: Int = Protokoll.ABTASTRATE) {
    private val stufen = Array(ORDNUNG / 2) { k ->
        // Butterworth: Güte der Stufe k
        Stufe(GRENZE_HZ, fs.toDouble(), 1 / (2 * cos(PI * (2 * k + 1) / (2 * ORDNUNG))))
    }
    private var aus = ShortArray(Protokoll.WERTE_JE_BLOCK)

    /** Ist im Filter nichts mehr gespeichert? So ist es vor dem ersten Wert und wieder nach digitaler Stille. */
    internal val ruht: Boolean get() = stufen.all { it.ruht }

    /**
     * Filtert die ersten [anzahl] Werte von [daten]. Zurück kommt immer derselbe Puffer (er kann länger sein als
     * [anzahl]); sein Inhalt gilt bis zum nächsten Aufruf. Was über den Wertebereich hinausschwingt, wird begrenzt.
     */
    fun filtern(daten: ShortArray, anzahl: Int): ShortArray {
        if (aus.size < anzahl) aus = ShortArray(anzahl)
        for (i in 0 until anzahl) {
            var x = daten[i].toDouble()
            for (s in stufen) x = s.schritt(x)
            aus[i] = round(x).coerceIn(-32768.0, 32767.0).toInt().toShort()
        }
        for (s in stufen) s.ruhen()
        return aus
    }

    /** Biquad-Hochpass (RBJ) in transponierter Direktform II */
    private class Stufe(fc: Double, fs: Double, q: Double) {
        private val b0: Double
        private val b1: Double
        private val b2: Double
        private val a1: Double
        private val a2: Double
        private var z1 = 0.0
        private var z2 = 0.0

        val ruht: Boolean get() = z1 == 0.0 && z2 == 0.0

        init {
            val w = 2 * PI * fc / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            val a0 = 1 + alpha
            b0 = (1 + c) / 2 / a0
            b1 = -(1 + c) / a0
            b2 = b0
            a1 = -2 * c / a0
            a2 = (1 - alpha) / a0
        }

        fun schritt(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        /**
         * Bei digitaler Stille klingt das Gespeicherte immer weiter ab und käme nach gut einer Zehntelsekunde zu den
         * denormalen Zahlen (unter etwa 1e-308). Dort bleibt es hängen, und manche Prozessoren rechnen damit sehr
         * langsam. So weit kommt es nicht: Was unter [WINZIG] liegt, wird nach jedem Block zu null.
         */
        fun ruhen() {
            if (abs(z1) < WINZIG && abs(z2) < WINZIG) {
                z1 = 0.0
                z2 = 0.0
            }
        }
    }

    companion object {
        /** Grenze des Filters: Hier bleiben 71 % (−3 dB), darunter fällt es steil ab. */
        const val GRENZE_HZ = 15_000.0
        const val ORDNUNG = 24
        /** Weit unter einem Zählschritt der 16-Bit-Werte (der ist 1) und weit über den denormalen Zahlen */
        private const val WINZIG = 1e-20
    }
}
