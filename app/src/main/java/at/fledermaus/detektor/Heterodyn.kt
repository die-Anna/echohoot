package at.fledermaus.detektor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Überlagerungsempfänger wie bei klassischen Detektoren: Signal mit der
 * eingestellten Frequenz mischen, alles über ~8 kHz wegfiltern (6. Ordnung, damit nach dem
 * Heruntertakten auf 48 kHz nichts von 24–40 kHz zurückfaltet), von 192 kHz auf 48 kHz
 * heruntertakten und abspielen. Übersteuerung wird weich begrenzt statt hart abgeschnitten.
 * Die Abtastwerte kommen in der App schon durch den [Ultraschallfilter]: Was unter dessen Grenze liegt, ist stark
 * gedämpft.
 */
class Heterodyn {
    @Volatile var frequenzHz = 45_000f
    @Volatile var an = true

    private val fs = Protokoll.ABTASTRATE.toFloat()
    private var phase = 0.0
    private val tiefpass = Array(3) { Biquad() }
    private var teiler = 0
    private val aus = ShortArray(1024)
    private var ausPos = 0
    @Volatile private var spur: AudioTrack? = null
    private var problemGemeldet = false
    /** Wird einmal aufgerufen, wenn das Abspielen ausfällt (Aufruf im Daten-Thread). */
    @Volatile var beiProblem: ((String) -> Unit)? = null

    init {
        // Butterworth 6. Ordnung als drei Biquads, Grenze 8 kHz
        val q = floatArrayOf(0.5176f, 0.7071f, 1.9319f)
        for (i in 0..2) tiefpass[i].tiefpass(8_000f, fs, q[i])
    }

    fun starten() {
        if (spur != null) return
        val min = AudioTrack.getMinBufferSize(
            AUSRATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        spur = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(AUSRATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(min, AUSRATE / 5 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
            .also {
                // etwas Stille vorab, damit der Start nicht gleich leerläuft und knackt
                it.write(ShortArray(AUSRATE * VORLAUF_MS / 1000), 0, AUSRATE * VORLAUF_MS / 1000)
                it.play()
            }
        problemGemeldet = false
    }

    fun stoppen() {
        spur?.run { stop(); release() }
        spur = null
    }

    fun werte(daten: ShortArray, anzahl: Int) {
        val s = spur ?: return
        verarbeiten(daten, anzahl) { puffer, n -> ausgeben(s, puffer, n) }
    }

    /** Mischen, filtern, heruntertakten; jedes volle Stück Ausgabe geht an [senke] (der Test fängt es dort ab). */
    internal fun verarbeiten(daten: ShortArray, anzahl: Int, senke: (ShortArray, Int) -> Unit) {
        val schritt = 2 * PI * frequenzHz / fs
        for (i in 0 until anzahl) {
            var x = daten[i] / 32768f * cos(phase).toFloat()
            phase += schritt
            if (phase > 2 * PI) phase -= 2 * PI
            x = tiefpass[2].schritt(tiefpass[1].schritt(tiefpass[0].schritt(x)))
            if (++teiler == 4) {
                teiler = 0
                val y = if (an) tanh(x * VERSTAERKUNG) else 0f
                aus[ausPos++] = (y * 32767).toInt().toShort()
                if (ausPos == aus.size) {
                    senke(aus, ausPos)
                    ausPos = 0
                }
            }
        }
    }

    /**
     * Nicht blockierend schreiben: Ist der Puffer voll, wird der Rest verworfen (lieber ein Knacks
     * als ein Ton, der immer weiter hinterherhinkt). Negative Werte sind Fehler (z. B. Gerät weg).
     */
    private fun ausgeben(s: AudioTrack, puffer: ShortArray, anzahl: Int) {
        val n = s.write(puffer, 0, anzahl, AudioTrack.WRITE_NON_BLOCKING)
        if (n < 0 && !problemGemeldet) {
            problemGemeldet = true
            beiProblem?.invoke("Ton fällt aus")
        }
    }

    private class Biquad {
        private var b0 = 0f; private var b1 = 0f; private var b2 = 0f
        private var a1 = 0f; private var a2 = 0f
        private var z1 = 0f; private var z2 = 0f

        fun tiefpass(fc: Float, fs: Float, q: Float) {
            val w = 2 * PI * fc / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            val a0 = 1 + alpha
            b0 = ((1 - c) / 2 / a0).toFloat()
            b1 = ((1 - c) / a0).toFloat()
            b2 = b0
            a1 = (-2 * c / a0).toFloat()
            a2 = ((1 - alpha) / a0).toFloat()
        }

        fun schritt(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    companion object {
        const val AUSRATE = 48_000
        /**
         * Einstellbereich der Hörfrequenz für Regler und Antippen. Tiefer geht es nirgends: Unter [MIN_HZ] dämpft der
         * [Ultraschallfilter], die Mitte des Hörfensters läge dort im stark gedämpften Bereich. Nach oben folgt die
         * Automatik Rufen auch über [MAX_HZ] hinaus, so weit die Ruferkennung sucht.
         */
        const val MIN_HZ = 15_000f
        const val MAX_HZ = 90_000f
        private const val VORLAUF_MS = 80
        /** Mischen halbiert die Amplitude, Fledermausrufe sind oft leise. */
        val VERSTAERKUNG = 8f * sqrt(2f)
    }
}
