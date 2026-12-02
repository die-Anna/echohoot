package at.fledermaus.detektor

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10

/**
 * Rechnet aus dem Abtaststrom Spektrogramm-Spalten (Hann-Fenster, 50 % Überlappung).
 * Eine Spalte enthält [BINS] Werte in dB relativ zum Vollausschlag.
 */
class Spektrum(private val spalte: (FloatArray) -> Unit) {

    private val fft = Fft(N)
    private val fenster = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / (N - 1))).toFloat() }
    private val ring = FloatArray(N)
    private var pos = 0
    private var seitHop = 0
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val db = FloatArray(BINS)

    /** Bezug: Sinus mit Vollausschlag ergibt etwa 0 dB. */
    private val bezug = run {
        val summe = fenster.sum()
        (summe / 2f) * (summe / 2f)
    }

    fun werte(daten: ShortArray, anzahl: Int) {
        for (i in 0 until anzahl) {
            ring[pos] = daten[i] / 32768f
            pos = (pos + 1) and (N - 1)
            if (++seitHop == HOP) {
                seitHop = 0
                rechnen()
            }
        }
    }

    private fun rechnen() {
        for (i in 0 until N) {
            re[i] = ring[(pos + i) and (N - 1)] * fenster[i]
            im[i] = 0f
        }
        fft.transformieren(re, im)
        for (k in 0 until BINS) {
            val p = (re[k] * re[k] + im[k] * im[k]) / bezug
            db[k] = (10 * log10(p + 1e-12f))
        }
        spalte(db)
    }

    companion object {
        const val N = 512
        const val HOP = 256
        const val BINS = N / 2
        const val HZ_JE_BIN = Protokoll.ABTASTRATE.toFloat() / N
    }
}
