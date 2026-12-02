package at.fledermaus.detektor

import java.io.File

/**
 * Hebt die letzten Abtastwerte auf und schreibt auf Wunsch einen Ausschnitt als WAV.
 * [planen] merkt sich die Datei; [NACHLAUF_S] später wird die letzte [LAENGE_S] Sekunde gespeichert,
 * damit der Ausschnitt den ersten Ruf und die folgenden enthält.
 */
class Aufnahme {
    private val fs = Protokoll.ABTASTRATE
    private val ring = ShortArray((fs * (LAENGE_S + 0.5)).toInt())
    private var pos = 0
    private var gesamt = 0L
    private var bei = -1L
    private var datei: File? = null

    @Synchronized
    fun werte(daten: ShortArray, anzahl: Int) {
        for (i in 0 until anzahl) {
            ring[pos] = daten[i]
            pos++
            if (pos == ring.size) pos = 0
        }
        gesamt += anzahl
        val d = datei
        if (d != null && gesamt >= bei) {
            datei = null
            val n = (LAENGE_S * fs).toInt()
            var p = (pos - n + ring.size) % ring.size
            val clip = ShortArray(n) { val w = ring[p]; p = (p + 1) % ring.size; w }
            Thread({
                try {
                    Wav.schreiben(d, clip, fs)
                } catch (_: Exception) {
                    // Schreiben missglückt (Speicher voll …): halbe Datei weg, das Log speichert dann ohne Aufnahme
                    d.delete()
                }
            }, "aufnahme").start()
        }
    }

    /** Höchstens eine Aufnahme gleichzeitig; eine schon geplante gewinnt. */
    @Synchronized
    fun planen(ziel: File): Boolean {
        if (datei != null) return false
        datei = ziel
        bei = gesamt + (NACHLAUF_S * fs).toLong()
        return true
    }

    /** Geplante, noch nicht geschriebene Aufnahme verwerfen (Quelle gestoppt). */
    @Synchronized
    fun stoppen() {
        datei = null
        bei = -1L
    }

    companion object {
        const val LAENGE_S = 1.0
        const val NACHLAUF_S = 0.6

        /** Unter so viel freiem Speicher (Byte) gibt es keine Tonaufnahme; eine Aufnahme braucht rund 0,4 MB. */
        const val MIN_FREI_BYTE = 200_000_000L

        /** Darf aufgenommen werden? Reine Funktion, damit ein Test sie abdeckt. */
        fun platzReicht(freiByte: Long): Boolean = freiByte >= MIN_FREI_BYTE

        private val platzHinweisGezeigt = java.util.concurrent.atomic.AtomicBoolean(false)

        /** Wahr beim ersten Aufruf je Sitzung (Prozess): dann einmal den Hinweis „Speicher fast voll“ zeigen. */
        fun platzHinweisFaellig(): Boolean = platzHinweisGezeigt.compareAndSet(false, true)

        const val TEXT_SPEICHER_VOLL =
            "Der Speicher am Handy ist fast voll. Das Log schreibt weiter mit, speichert aber keine Tonaufnahmen mehr. Bitte Platz schaffen, etwa durch Löschen alter Fotos oder Videos."
        const val TEXT_SPEICHERN_FEHLT =
            "Der Eintrag im Log konnte nicht gespeichert werden. Vermutlich ist der Speicher am Handy voll."
    }
}
