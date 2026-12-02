package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Zwei kleine Tests ohne Android-Laufzeit: Dateinamen des DateiProviders und die Mischfrequenz des Heterodyns. */
class KleinesTest {

    @Test
    fun dateiProviderLaesstNurEinfacheNamenDurch() {
        assertTrue(DateiProvider.NAME.matches("log.csv"))
        assertTrue(DateiProvider.NAME.matches("begegnung_12-3.wav"))
        // Pfade und Wege nach oben dürfen nie durchkommen
        assertFalse(DateiProvider.NAME.matches("../log.csv"))
        assertFalse(DateiProvider.NAME.matches("..\\log.csv"))
        assertFalse(DateiProvider.NAME.matches("a/log.csv"))
        assertFalse(DateiProvider.NAME.matches("/etc/passwd"))
        assertFalse(DateiProvider.NAME.matches("../../x.wav"))
        assertFalse(DateiProvider.NAME.matches(".."))
        // andere Endungen sind nicht freigegeben
        assertFalse(DateiProvider.NAME.matches("log.db"))
        assertFalse(DateiProvider.NAME.matches("log.csv.sh"))
    }

    @Test
    fun heterodynMachtAusEinemSinusBei45kHzUndHoerfrequenz44kHzRund1kHz() {
        val h = Heterodyn()
        h.frequenzHz = 44_000f
        val fs = Protokoll.ABTASTRATE
        val eingang = ShortArray(fs) { i ->
            (0.2 * 32767 * sin(2 * PI * 45_000.0 * i / fs)).toInt().toShort()
        }
        val ausgabe = ArrayList<Short>()
        // in Blöcken zu 252 Werten wie von der USB-Quelle
        var pos = 0
        while (pos < eingang.size) {
            val n = minOf(Protokoll.WERTE_JE_BLOCK, eingang.size - pos)
            h.verarbeiten(eingang.copyOfRange(pos, pos + n), n) { puffer, m ->
                for (i in 0 until m) ausgabe.add(puffer[i])
            }
            pos += n
        }
        assertTrue("zu wenig Ausgabe: ${ausgabe.size}", ausgabe.size > Heterodyn.AUSRATE / 2)
        // erste 0,1 s (Einschwingen des Filters) weglassen, Nulldurchgänge in der Restzeit zählen
        val ab = Heterodyn.AUSRATE / 10
        var durchgaenge = 0
        for (i in ab + 1 until ausgabe.size) {
            if ((ausgabe[i - 1] < 0) != (ausgabe[i] < 0)) durchgaenge++
        }
        val sekunden = (ausgabe.size - ab) / Heterodyn.AUSRATE.toDouble()
        val hz = durchgaenge / 2.0 / sekunden
        assertEquals("Ton bei $hz Hz", 1000.0, hz, 30.0)
        // und es kommt auch etwas an (nicht nur Stille)
        val spitze = ausgabe.drop(ab).maxOf { kotlin.math.abs(it.toInt()) }
        // Pegel festhalten (Verstärkung 8·√2 mit Sättigung): bei Eingang 0,2 rund tanh(1,13) · 32767
        assertTrue("Spitze $spitze", spitze in 20_000..30_000)
    }
}
