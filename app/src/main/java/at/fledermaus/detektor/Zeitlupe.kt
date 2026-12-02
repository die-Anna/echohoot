package at.fledermaus.detektor

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Zeitdehnung: Die letzten [AUSSCHNITT_S] Sekunden werden nach einer Rufserie
 * zehnmal langsamer abgespielt. Aus 45 kHz werden 4,5 kHz, die Form der Rufe bleibt hörbar.
 *
 * [werte] und [rufGefunden] laufen im Daten-Thread, das Abspielen in einem eigenen Thread.
 * [abspielen] im Companion verwendet auch das Log für gespeicherte Aufnahmen.
 */
class Zeitlupe {
    @Volatile var an = false
    @Volatile var spielt = false; private set

    private val fs = Protokoll.ABTASTRATE
    private val ring = ShortArray(fs * 2)
    private var pos = 0
    private var gesamt = 0L
    /** Wann (in Abtastwerten) der Ausschnitt fertig ist; −1 = nichts geplant */
    private var ausloesenBei = -1L

    fun werte(daten: ShortArray, anzahl: Int) {
        for (i in 0 until anzahl) {
            ring[pos] = daten[i]
            pos = (pos + 1) % ring.size
        }
        gesamt += anzahl
        if (ausloesenBei in 0..gesamt) {
            ausloesenBei = -1
            if (an && !spielt) {
                val n = (AUSSCHNITT_S * fs).toInt()
                var p = (pos - n + ring.size) % ring.size
                val clip = ShortArray(n) { val w = ring[p]; p = (p + 1) % ring.size; w }
                spielt = true
                abspielen(clip, fs) { spielt = false }
            }
        }
    }

    /** Ein Ruf wurde erkannt: kurz weiter aufnehmen, dann abspielen. */
    fun rufGefunden() {
        if (!an || spielt || ausloesenBei >= 0) return
        ausloesenBei = gesamt + (NACHLAUF_S * fs).toLong()
    }

    companion object {
        const val DEHNUNG = 10
        private const val AUSSCHNITT_S = 0.6
        private const val NACHLAUF_S = 0.4

        /**
         * Spielt [roh] (Abtastrate [fs]) zehnmal langsamer ab, in einem eigenen Thread.
         * Vorher Hörschall sperren (Brummen, Sprache) und Lautstärke angleichen, siehe [aufbereiten].
         * [roh] darf nach dem Aufruf nicht mehr verändert werden.
         */
        fun abspielen(roh: ShortArray, fs: Int, fertig: () -> Unit = {}) {
            val t = Thread({
                val rate = fs / DEHNUNG
                var spur: AudioTrack? = null
                try {
                    // das Aufbereiten läuft auch hier, damit weder der Daten-Thread noch die Oberfläche darauf wartet
                    val pcm = aufbereiten(roh, fs)
                    // inzwischen von einer neueren Wiedergabe abgelöst: gar nicht erst anspielen
                    if (Thread.interrupted()) return@Thread
                    spur = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setSampleRate(rate)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build(),
                        )
                        .setBufferSizeInBytes(pcm.size * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()
                    spur.write(pcm, 0, pcm.size)
                    spur.play()
                    Thread.sleep(pcm.size * 1000L / rate + 200)
                    spur.stop()
                } catch (_: Exception) {
                } finally {
                    spur?.release()
                    abmelden(Thread.currentThread())
                    fertig()
                }
            }, "zeitlupe")
            anmelden(t)
            t.start()
        }

        private var spieler: Thread? = null

        /** Nie zwei Wiedergaben übereinander: die vorherige wird abgebrochen. */
        @Synchronized
        private fun anmelden(t: Thread) {
            spieler?.interrupt()
            spieler = t
        }

        @Synchronized
        private fun abmelden(t: Thread) {
            if (spieler === t) spieler = null
        }

        /** Spitzenpegel der Wiedergabe in Bruchteilen des Vollausschlags (Zeitlupe und Log). */
        internal const val ZIELPEGEL = 0.3f

        internal fun aufbereiten(roh: ShortArray, fs: Int): ShortArray {
            // Was die App seit dem Ultraschallfilter aufhebt, ist schon gefiltert; Aufnahmen aus älteren Fassungen
            // sind es nicht. Darum hier immer noch einmal: Abgespielt wird nichts, was nicht durch den Filter ging.
            val ein = Ultraschallfilter(fs).filtern(roh, roh.size)
            val hp = hochpass(15_000.0, fs.toDouble(), 0.7071)
            var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f
            val aus = FloatArray(roh.size)
            var spitze = 1e-6f
            for (i in roh.indices) {
                val x = ein[i] / 32768f
                val y = hp[0] * x + hp[1] * x1 + hp[2] * x2 - hp[3] * y1 - hp[4] * y2
                x2 = x1; x1 = x; y2 = y1; y1 = y
                aus[i] = y
                spitze = maxOf(spitze, abs(y))
            }
            // auf 30 % Vollausschlag (rund −10 dBFS) bringen, damit der Sprung gegenüber dem leisen
            // Echtzeit-Ton klein bleibt; Rauschen nicht endlos hochziehen
            val faktor = minOf(ZIELPEGEL / spitze, 200f)
            return ShortArray(aus.size) { (aus[it] * faktor * 32767).toInt().toShort() }
        }

        /** Biquad-Hochpass (RBJ): b0, b1, b2, a1, a2 */
        private fun hochpass(fc: Double, fs: Double, q: Double): FloatArray {
            val w = 2 * PI * fc / fs
            val alpha = sin(w) / (2 * q)
            val c = cos(w)
            val a0 = 1 + alpha
            return floatArrayOf(
                ((1 + c) / 2 / a0).toFloat(),
                (-(1 + c) / a0).toFloat(),
                ((1 + c) / 2 / a0).toFloat(),
                (-2 * c / a0).toFloat(),
                ((1 - alpha) / a0).toFloat(),
            )
        }
    }
}
