package at.fledermaus.detektor

import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hörbar und gespeichert wird nur Ultraschall: Der [Ultraschallfilter] sperrt Hörschall (Sprache), bevor etwas in den
 * Echtzeit-Ton, in die Zeitlupe oder in eine Aufnahme kommt. Gemessen wird mit einzelnen Tönen, in Blöcken wie
 * von der USB-Quelle.
 */
class UltraschallfilterTest {
    private val fs = Protokoll.ABTASTRATE

    /** Töne im Hörbereich: Bis hier herauf reicht, was Sprache ausmacht, samt dem Großteil der Zischlaute */
    private val hoerschall = doubleArrayOf(100.0, 300.0, 1_000.0, 3_000.0, 5_000.0, 8_000.0, 10_000.0)

    private fun ton(hz: Double, amplitude: Double, sekunden: Double = 0.5): ShortArray =
        ShortArray((fs * sekunden).toInt()) { (amplitude * 32767 * sin(2 * PI * hz * it / fs)).toInt().toShort() }

    private fun summe(a: ShortArray, b: ShortArray) = ShortArray(a.size) { (a[it] + b[it]).toShort() }

    /** In Blöcken zu 252 Werten durch [stufe]; die Ausgabe wird aneinandergehängt. */
    private fun inBloecken(eingang: ShortArray, stufe: (ShortArray, Int, (ShortArray, Int) -> Unit) -> Unit): ShortArray {
        val aus = ArrayList<Short>()
        var pos = 0
        while (pos < eingang.size) {
            val n = minOf(Protokoll.WERTE_JE_BLOCK, eingang.size - pos)
            stufe(eingang.copyOfRange(pos, pos + n), n) { p, m -> for (i in 0 until m) aus.add(p[i]) }
            pos += n
        }
        return aus.toShortArray()
    }

    private fun gefiltert(eingang: ShortArray): ShortArray {
        val f = Ultraschallfilter()
        return inBloecken(eingang) { block, n, senke -> senke(f.filtern(block, n), n) }
    }

    /** Wie in der App: erst der Filter, dann der Echtzeit-Ton */
    private fun echtzeit(hoerfrequenz: Float, eingang: ShortArray): ShortArray {
        val f = Ultraschallfilter()
        val h = Heterodyn()
        h.frequenzHz = hoerfrequenz
        return inBloecken(eingang) { block, n, senke -> h.verarbeiten(f.filtern(block, n), n, senke) }
    }

    /** Amplitude des Anteils bei [hz] in Bruchteilen des Vollausschlags, ab dem Wert [ab] (Einschwingen weglassen) */
    private fun anteil(x: ShortArray, rate: Int, hz: Double, ab: Int): Double {
        var re = 0.0
        var im = 0.0
        for (i in ab until x.size) {
            val w = 2 * PI * hz * i / rate
            val v = x[i] / 32768.0
            re += v * cos(w)
            im += v * sin(w)
        }
        return 2 * sqrt(re * re + im * im) / (x.size - ab)
    }

    private fun effektiv(x: ShortArray, ab: Int): Double {
        var s = 0.0
        for (i in ab until x.size) { val v = x[i] / 32768.0; s += v * v }
        return sqrt(s / (x.size - ab))
    }

    private fun db(x: Double) = if (x <= 0.0) Double.NEGATIVE_INFINITY else 20 * log10(x)

    /** Um wie viel dB der Filter einen Ton verändert */
    private fun filterDb(hz: Double): Double {
        val a = 0.5
        return db(anteil(gefiltert(ton(hz, a)), fs, hz, fs / 20) / a)
    }

    /** Verstärkung von Filter und Echtzeit-Ton zusammen in dB */
    private fun echtzeitDb(hoerfrequenz: Float, hz: Double, amplitude: Double): Double =
        db(effektiv(echtzeit(hoerfrequenz, ton(hz, amplitude)), Heterodyn.AUSRATE / 10) / (amplitude / sqrt(2.0)))

    @Test
    fun filterSperrtHoerschallUndLaesstUltraschallDurch() {
        // Die Grenze steht auch in den Texten zur App; darum hier als Zahl und nicht nur über die Konstante
        assertEquals(15_000.0, Ultraschallfilter.GRENZE_HZ, 0.0)
        for (hz in hoerschall) {
            val d = filterDb(hz)
            assertTrue("$hz Hz: $d dB", d < -85.0)
        }
        // die Flanke: steil, aber keine Wand (die Zahlen stehen so im Kommentar der Klasse)
        assertTrue(filterDb(12_000.0) < -45.0)
        assertEquals(-30.9, filterDb(13_000.0), 1.0)
        assertEquals(-15.1, filterDb(14_000.0), 0.5)
        assertEquals(-3.0, filterDb(15_000.0), 0.2)
        // ab 16 kHz geht praktisch alles durch, also auch der Große Abendsegler (ab etwa 17 kHz)
        assertEquals(0.0, filterDb(16_000.0), 0.3)
        for (hz in doubleArrayOf(17_000.0, 20_000.0, 25_000.0, 45_000.0, 80_000.0, 90_000.0)) {
            assertEquals("$hz Hz", 0.0, filterDb(hz), 0.1)
        }
    }

    @Test
    fun echtzeitMachtBeiKeinerHoerfrequenzHoerschallHoerbar() {
        // Die tiefste einstellbare Hörfrequenz liegt nicht unter der Grenze des Filters
        assertTrue(Heterodyn.MIN_HZ >= Ultraschallfilter.GRENZE_HZ)
        // Bezug: ein leiser Ton mitten im Hörfenster (leise, damit die weiche Begrenzung nicht mitspielt)
        val bezug = echtzeitDb(45_000f, 46_000.0, 0.01)
        for (f0 in floatArrayOf(Heterodyn.MIN_HZ, 16_000f, 18_000f, 20_000f, 25_000f, 45_000f, Heterodyn.MAX_HZ)) {
            for (hz in hoerschall) {
                // lauter Hörschall (halber Vollausschlag) kommt mindestens 70 dB leiser an als Ultraschall im Hörfenster
                val d = echtzeitDb(f0, hz, 0.5) - bezug
                assertTrue("Hörfrequenz $f0 Hz, Ton $hz Hz: $d dB", d < -70.0)
            }
        }
        // knapp unter der Grenze bleibt ein Rest: bei 12 kHz höchstens ein Hundertstel, auch mit dem Regler ganz unten
        val rest = echtzeitDb(Heterodyn.MIN_HZ, 12_000.0, 0.5) - bezug
        assertTrue("12 kHz: $rest dB", rest < -40.0)
        // Ultraschall bleibt hörbar, auch ganz unten beim Großen Abendsegler
        assertEquals(0.0, echtzeitDb(18_000f, 17_500.0, 0.01) - bezug, 1.0)
        assertEquals(0.0, echtzeitDb(20_000f, 21_000.0, 0.01) - bezug, 1.0)
        assertEquals(0.0, echtzeitDb(Heterodyn.MAX_HZ, 89_000.0, 0.01) - bezug, 1.0)
    }

    @Test
    fun zeitlupeUndAnhoerenSpielenKeinenHoerschall() {
        // Ein ungefilterter Ausschnitt (so sehen Aufnahmen aus älteren Fassungen der App aus): Hörschall und ein Ruf
        // bei 45 kHz, beide gleich laut
        for (hz in hoerschall) {
            val aus = Zeitlupe.aufbereiten(summe(ton(hz, 0.2, 0.6), ton(45_000.0, 0.2, 0.6)), fs)
            val d = db(anteil(aus, fs, hz, fs / 20) / anteil(aus, fs, 45_000.0, fs / 20))
            assertTrue("$hz Hz: $d dB", d < -80.0)
        }
    }

    @Test
    fun aufnahmeEnthaeltNurUltraschall() {
        val datei = File.createTempFile("test", ".wav")
        try {
            datei.delete()
            val aufnahme = Aufnahme()
            val filter = Ultraschallfilter()
            // 1 kHz und 45 kHz, je −20 dBFS, 3 s lang; nach 1,5 s wird die Aufnahme geplant
            val eingang = summe(ton(1_000.0, 0.1, 3.0), ton(45_000.0, 0.1, 3.0))
            var geplant = false
            var pos = 0
            while (pos < eingang.size) {
                val n = minOf(Protokoll.WERTE_JE_BLOCK, eingang.size - pos)
                if (!geplant && pos > fs * 3 / 2) geplant = aufnahme.planen(datei)
                aufnahme.werte(filter.filtern(eingang.copyOfRange(pos, pos + n), n), n)
                pos += n
            }
            // geschrieben wird in einem eigenen Thread
            var warten = 0
            while (!datei.isFile && warten++ < 200) Thread.sleep(50)
            assertTrue("keine Aufnahme geschrieben", datei.isFile)
            val (pcm, rate) = Wav.lesen(datei)
            assertEquals(fs, rate)
            assertEquals(fs, pcm.size)
            assertTrue("1 kHz: ${db(anteil(pcm, rate, 1_000.0, 0))} dBFS", db(anteil(pcm, rate, 1_000.0, 0)) < -90.0)
            assertEquals(-20.0, db(anteil(pcm, rate, 45_000.0, 0)), 0.2)
        } finally {
            datei.delete()
            File(datei.path + ".teil").delete()
        }
    }

    @Test
    fun blockgroesseUndStilleAendernNichts() {
        // Ton, eine Sekunde digitale Stille, wieder Ton
        val teil = summe(ton(3_000.0, 0.3, 0.2), ton(40_000.0, 0.3, 0.2))
        val eingang = teil + ShortArray(fs) + teil
        val amStueck = Ultraschallfilter().filtern(eingang, eingang.size).copyOf(eingang.size)
        assertArrayEquals(amStueck, gefiltert(eingang))
        // in der Stille klingt der Filter ganz ab …
        val stilleAb = teil.size + fs / 10
        for (i in stilleAb until teil.size + fs) assertEquals(0, amStueck[i].toInt())
        // … und danach kommt der Ultraschall wieder wie vorher durch
        val danach = amStueck.copyOfRange(teil.size + fs, eingang.size)
        assertEquals(db(0.3), db(anteil(danach, fs, 40_000.0, fs / 20)), 0.3)
        assertTrue(db(anteil(danach, fs, 3_000.0, fs / 20)) < -80.0)
    }

    @Test
    fun nachStilleRuhtDerFilter() {
        val filter = Ultraschallfilter()
        assertTrue(filter.ruht)
        val laut = ton(40_000.0, 0.5, 0.1)
        filter.filtern(laut, laut.size)
        assertFalse(filter.ruht)
        // eine Zehntelsekunde digitale Stille, in Blöcken wie von der USB-Quelle: Danach ist nichts mehr gespeichert,
        // auch kein Rest, der später bei den denormalen Zahlen hängen bliebe
        val stille = ShortArray(Protokoll.WERTE_JE_BLOCK)
        repeat(fs / 10 / stille.size) { filter.filtern(stille, stille.size) }
        assertTrue(filter.ruht)
    }

    @Test
    fun uebersteuerungWirdBegrenztUndBrichtNichtUm() {
        // Ein Rechteck mit Vollausschlag (24 kHz) schwingt hinter dem Filter weit über den Wertebereich hinaus. Zum
        // Vergleich dasselbe Rechteck mit einem Viertel der Höhe: Herauskommen muss das Vierfache davon, auf den
        // Wertebereich begrenzt.
        val n = fs / 10
        fun rechteck(hoehe: Int) = ShortArray(n) { (if (it / 4 % 2 == 0) hoehe else -hoehe).toShort() }
        val klein = Ultraschallfilter().filtern(rechteck(8_191), n).copyOf(n)
        val gross = Ultraschallfilter().filtern(rechteck(4 * 8_191), n).copyOf(n)
        var oben = 0
        var unten = 0
        for (i in 0 until n) {
            val soll = (4 * klein[i]).coerceIn(-32768, 32767)
            // 3 Zählschritte Spielraum: Beide Ausgaben sind gerundet, die kleine wird danach vervierfacht
            assertEquals("Wert $i", soll.toDouble(), gross[i].toDouble(), 3.0)
            if (gross[i].toInt() == 32767) oben++
            if (gross[i].toInt() == -32768) unten++
        }
        assertTrue("begrenzt wurde oben $oben-mal und unten $unten-mal", oben > 100 && unten > 100)
    }

    @Test
    fun leiseRufeWerdenGerundetNichtAbgeschnitten() {
        // Ein ferner Ruf mit nur 3 Zählschritten: Würde der Filter abschneiden statt runden, käme er deutlich leiser an
        val leise = ShortArray(fs / 2) { Math.round(3 * sin(2 * PI * 45_000.0 * it / fs)).toInt().toShort() }
        val aus = Ultraschallfilter().filtern(leise, leise.size).copyOf(leise.size)
        assertEquals(db(anteil(leise, fs, 45_000.0, fs / 20)), db(anteil(aus, fs, 45_000.0, fs / 20)), 0.7)
    }
}
