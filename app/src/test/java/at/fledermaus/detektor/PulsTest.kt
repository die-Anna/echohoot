package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Tastgrad-Wächter und Zähler mit künstlichen Ruf-Folgen, ohne Signalverarbeitung
 * (Durchsicht 2, Entscheidung 14). Die Erwartungen sind gegen die Regeln des Wächters nachgerechnet:
 * Fenster 5 s, ab 25 Rufen bei jedem 5. Ruf prüfen, Tastgrad ≥ 0,3, Median der lautesten Frequenz unter 60 kHz,
 * Regelmäßigkeit ≥ 0,8, Geltung bis 3 s nach dem auslösenden Ruf.
 */
class PulsTest {

    private fun ruf(start: Double, dauerMs: Float = 4f, khz: Float = 35f) =
        Ruf(start, dauerMs, khz + 5, khz - 5, khz, 10f, 30f)

    private fun zwerg(start: Double) = Ruf(start, 6f, 56f, 45f, 46f, 10f, 30f)
    private fun mausohr(start: Double) = Ruf(start, 3f, 80f, 30f, 45f, 50f, 30f)
    private fun stoerung(start: Double) = Ruf(start, 1f, 70f, 70f, 70f, 0f, 30f)

    /** Wächter und Zähler wie in MainActivity: erst der Wächter, sein Urteil geht an den Zähler. */
    private class Lauf {
        val waechter = Pulswaechter()
        val urteile = ArrayList<Pulswaechter.Urteil>()
        val fertig = ArrayList<LogEintrag>()
        val weg = ArrayList<LogEintrag>()
        val zaehler = Begegnungszaehler(
            begonnen = { Zusatz() },
            beendet = { fertig.add(it) },
            verworfen = { weg.add(it) },
        )

        /** Wanduhr = Zeit des Rufs, wie im echten Betrieb. */
        fun ruf(r: Ruf) {
            val u = waechter.ruf(r)
            urteile.add(u)
            zaehler.ruf(r, 1_000_000L + r.startMs.toLong(), u)
        }
    }

    /** n Rufe im festen Abstand; liefert das Urteil des Wächters je Ruf. */
    private fun folge(n: Int, abstandMs: Double, start: Double = 0.0, bau: (Double) -> Ruf): List<Pulswaechter.Urteil> {
        val w = Pulswaechter()
        return List(n) { w.ruf(bau(start + it * abstandMs)) }
    }

    // ---------- Regelmäßigkeit ----------

    @Test
    fun regelmaessigkeitDerAbstaende() {
        assertEquals(1.0, Pulswaechter.regelmaessig(DoubleArray(50) { 10.0 }), 1e-12)
        assertEquals(0.0, Pulswaechter.regelmaessig(doubleArrayOf(10.0, 10.0, 10.0)), 0.0)   // unter 4 Abständen
        // zwei Häufungen (Suchrufe und Schnarren) zählen beide
        assertEquals(1.0, Pulswaechter.regelmaessig(DoubleArray(100) { if (it % 2 == 0) 100.0 else 5.0 }), 1e-12)
        // gleichmäßig über 10 bis 40 ms verteilt: weit unter der Schwelle
        val z = Random(5)
        val streu = DoubleArray(300) { 10.0 + 30.0 * z.nextDouble() }
        assertTrue(Pulswaechter.regelmaessig(streu) < 0.7)
    }

    // ---------- Wächter ----------

    @Test
    fun dichteGleichmaessigeFolgeLoestAusUndSperrt() {
        // 700 Rufe alle 10 ms (7 s), je 4 ms lang: Tastgrad 0,4, 35 kHz, völlig regelmäßig.
        // Das Fenster hat ab dem 25. Ruf (Index 24) genug Rufe; geprüft wird beim 5. solchen Ruf: Index 28, dann alle 5.
        val u = folge(700, 10.0) { ruf(it) }
        for (i in 0 until 28) {
            assertFalse("Ruf $i", u[i].gesperrt)
            assertNull("Ruf $i", u[i].neuAbMs)
        }
        for (i in 28 until 700) assertTrue("Ruf $i", u[i].gesperrt)
        assertEquals(0.0, u[28].neuAbMs!!, 0.0)                  // das Fenster beginnt beim ersten Ruf
        for (i in 28 until 700) assertEquals("Ruf $i", (i - 28) % 5 == 0, u[i].neuAbMs != null)
        // Fenster von 5 s: beim letzten Auslösen (Index 698, 6980 ms) beginnt es bei 1980 ms
        assertEquals(1980.0, u[698].neuAbMs!!, 0.0)
    }

    @Test
    fun suchrufeEinerFledermausLoesenNieAus() {
        // rund 10 Rufe je Sekunde, 4 ms lang (Tastgrad 0,04), leicht unregelmäßig, 60 s
        val z = Random(1)
        val w = Pulswaechter()
        var t = 0.0
        var n = 0
        while (t < 60_000) {
            val u = w.ruf(ruf(t, dauerMs = 4f, khz = 45f))
            assertFalse("Ruf bei $t ms", u.gesperrt)
            assertNull(u.neuAbMs)
            t += 90.0 + 20.0 * z.nextDouble()
            n++
        }
        assertTrue(n > 500)
    }

    @Test
    fun fangversuchLoestNichtAus() {
        // Suchrufe alle 100 ms, dazwischen 0,5 s Schnarren: 100 sehr kurze Rufe (1 ms) im Abstand von 5 ms (Tastgrad 0,2)
        val w = Pulswaechter()
        var t = 0.0
        fun pruefen(r: Ruf) {
            val u = w.ruf(r)
            assertFalse("Ruf bei $t ms", u.gesperrt)
            assertNull(u.neuAbMs)
        }
        repeat(30) { pruefen(ruf(t, 4f, 45f)); t += 100.0 }          // 3 s Suchrufe
        repeat(100) { pruefen(ruf(t, 1f, 45f)); t += 5.0 }           // Schnarren
        repeat(50) { pruefen(ruf(t, 4f, 45f)); t += 100.0 }          // wieder Suchrufe
    }

    @Test
    fun dichteGleichmaessigeFolgeUeber60kHzLoestNichtAus() {
        val u = folge(700, 10.0) { ruf(it, 4f, 65f) }
        assertTrue(u.none { it.gesperrt || it.neuAbMs != null })
    }

    @Test
    fun unregelmaessigeFolgeLoestNichtAus() {
        // dicht (10 bis 40 ms), Tastgrad im Mittel über 0,3, aber nicht regelmäßig
        val z = Random(7)
        val w = Pulswaechter()
        var t = 0.0
        val abst = ArrayList<Double>()
        repeat(700) {
            val u = w.ruf(ruf(t, 12f, 35f))
            assertFalse("Ruf bei $t ms", u.gesperrt)
            assertNull(u.neuAbMs)
            val a = 10.0 + 30.0 * z.nextDouble()
            abst.add(a)
            t += a
        }
        // Vorbedingung: nur die Regelmäßigkeit hält sie auf (Tastgrad ist groß genug)
        assertTrue(Pulswaechter.regelmaessig(abst.toDoubleArray()) < Pulswaechter.MIN_REGELMASS)
        assertTrue(12.0 / abst.sorted()[abst.size / 2] >= Pulswaechter.MIN_TASTGRAD)
    }

    @Test
    fun dreiSekundenNachDemEndeIstDerWaechterWiederAus() {
        val w = Pulswaechter()
        var letzteAusloesung = -1.0
        for (i in 0 until 700) {
            val r = ruf(i * 10.0)
            if (w.ruf(r).neuAbMs != null) letzteAusloesung = r.startMs
        }
        assertEquals(6980.0, letzteAusloesung, 0.0)
        // bis 3 s nach dem letzten auslösenden Ruf gilt er (auch genau am Ende), danach nicht mehr
        assertTrue(w.ruf(ruf(letzteAusloesung + 3000.0)).gesperrt)
        assertFalse(w.ruf(ruf(letzteAusloesung + 3001.0)).gesperrt)
        // lange danach, das Fenster ist leer
        assertFalse(w.ruf(ruf(letzteAusloesung + 60_000.0)).gesperrt)
    }

    // ---------- Zähler mit Wächter ----------

    @Test
    fun gleichmaessigeDichtePulsfolgeIstEineZeilePulsfolge() {
        val l = Lauf()
        // 400 Rufe alle 10 ms, so geformt, dass jeder einzeln eine Zwergfledermaus wäre
        for (i in 0 until 400) l.ruf(zwerg(i * 10.0))
        l.zaehler.beenden()
        assertEquals(1, l.fertig.size)
        assertTrue(l.weg.isEmpty())
        val e = l.fertig[0]
        assertTrue(e.pulsfolge)
        assertNull(e.art)
        assertNull(e.latein)
        assertEquals(0f, e.sicherheit, 0f)
        assertEquals(400, e.rufe)
        assertEquals("Pulsfolge", e.artOder("Art unklar"))
    }

    @Test
    fun gleicheRufeImFledermausTaktBleibenEineArt() {
        val l = Lauf()
        for (i in 0 until 400) l.ruf(zwerg(i * 100.0))
        l.zaehler.beenden()
        assertEquals(1, l.fertig.size)
        assertFalse(l.fertig[0].pulsfolge)
        assertEquals("Zwergfledermaus", l.fertig[0].art)
        assertEquals(400, l.fertig[0].rufe)
    }

    @Test
    fun kleinsteMoeglichePulsfolgeHatGenugRufe() {
        // Eine Pulsfolge, die mit dem ersten Ruf der Begegnung beginnt, braucht bis zum ersten Auslösen 29 Rufe
        // (25 im Fenster, dann der 5. Prüfruf): kürzere Folgen sind nie eine Pulsfolge, auch nicht „unklar“ mit wenigen Rufen.
        for (n in 1..120) {
            val l = Lauf()
            for (i in 0 until n) l.ruf(zwerg(i * 10.0))
            l.zaehler.beenden()
            val puls = l.fertig.filter { it.pulsfolge }
            if (n < 29) {
                assertTrue("n=$n", puls.isEmpty())
            } else {
                assertEquals("n=$n", 1, puls.size)
                assertEquals("n=$n", n, puls[0].rufe)
            }
            for (e in puls) assertTrue("Pulsfolge mit ${e.rufe} Rufen", e.rufe >= 29)
        }
    }

    // ---------- Zähler allein (Urteile von Hand) ----------

    private class Sammler {
        val fertig = ArrayList<LogEintrag>()
        val weg = ArrayList<LogEintrag>()
        val z = Begegnungszaehler(begonnen = { Zusatz() }, beendet = { fertig.add(it) }, verworfen = { weg.add(it) })
    }

    private val gesperrt = Pulswaechter.Urteil(true, null)

    @Test
    fun haelfteGesperrtIstPulsfolge() {
        for ((anzahl, erwartet) in listOf(4 to false, 5 to true)) {
            val s = Sammler()
            for (i in 0 until 10) s.z.ruf(zwerg(i * 100.0), 1_000L + i * 100, if (i < anzahl) gesperrt else Pulswaechter.KEIN)
            s.z.beenden()
            assertEquals("gesperrt $anzahl von 10", 1, s.fertig.size)
            assertEquals("gesperrt $anzahl von 10", erwartet, s.fertig[0].pulsfolge)
            assertEquals(if (erwartet) null else "Zwergfledermaus", s.fertig[0].art)
        }
    }

    @Test
    fun gesperrteRufeZaehlenOhneArtbewertung() {
        // 3 gesperrte Zwerg-Rufe, dann 7 Rufe des Abendseglers: Summen und Anteil nur aus den 7
        fun abendsegler(t: Double) = Ruf(t, 18f, 24f, 19.5f, 20f, 5f, 30f)
        val ohne = Sammler()
        for (i in 0 until 7) ohne.z.ruf(abendsegler(i * 300.0), 1_000L + i * 300)
        ohne.z.beenden()
        val mit = Sammler()
        for (i in 0 until 3) mit.z.ruf(zwerg(i * 100.0), 1_000L + i * 100, gesperrt)
        for (i in 0 until 7) mit.z.ruf(abendsegler(300.0 + i * 300.0), 1_300L + i * 300)
        mit.z.beenden()
        assertEquals("Großer Abendsegler", ohne.fertig[0].art)
        assertEquals(10, mit.fertig[0].rufe)
        assertFalse(mit.fertig[0].pulsfolge)
        assertEquals("Großer Abendsegler", mit.fertig[0].art)
        assertEquals(ohne.fertig[0].sicherheit, mit.fertig[0].sicherheit, 0f)
    }

    @Test
    fun neuAusloesenSperrtDasFensterRueckwirkend() {
        // 10 Rufe (0 bis 900 ms), der 11. löst aus; das Fenster beginnt bei 500 ms → 5 + 1 = 6 gesperrt, 12 ≥ 11
        fun lauf(neuAb: Double): LogEintrag {
            val s = Sammler()
            for (i in 0 until 10) s.z.ruf(zwerg(i * 100.0), 1_000L + i * 100)
            s.z.ruf(zwerg(1000.0), 2_000L, Pulswaechter.Urteil(true, neuAb))
            s.z.beenden()
            return s.fertig.single()
        }
        assertTrue(lauf(500.0).pulsfolge)
        // beginnt das Fenster erst bei 600 ms: 4 + 1 = 5 gesperrt, 10 < 11
        val e = lauf(600.0)
        assertFalse(e.pulsfolge)
        assertEquals("Zwergfledermaus", e.art)
        assertEquals(11, e.rufe)
    }

    @Test
    fun rueckwirkendNurInDerLaufendenBegegnungAuchNachEinemArtwechsel() {
        val s = Sammler()
        for (i in 0 until 10) s.z.ruf(zwerg(i * 100.0), 1_000L + i * 100)
        // vier Mausohr-Rufe: beim vierten trennt der Zähler, die vier gehören dann zur neuen Begegnung,
        // wurden aber noch in der alten gemeldet
        for (i in 0 until 4) s.z.ruf(mausohr(1000.0 + i * 100.0), 2_000L + i * 100)
        // Der Wächter löst aus (Fenster ab 1000 ms) und sperrt diesen Ruf und den folgenden
        s.z.ruf(mausohr(1400.0), 2_400L, Pulswaechter.Urteil(true, 1000.0))
        s.z.ruf(mausohr(1500.0), 2_500L, gesperrt)
        s.z.beenden()
        // gezählt werden nur die zwei Rufe mit der Kennung der neuen Begegnung: 2 von 6 → keine Pulsfolge
        assertEquals(listOf("Zwergfledermaus" to 10, "Mausohr-Art" to 6), s.fertig.map { it.art to it.rufe })
        assertTrue(s.fertig.none { it.pulsfolge })
    }

    @Test
    fun pulsfolgeWirdNieVerworfen() {
        val unklar = Sammler()
        unklar.z.ruf(stoerung(0.0), 1_000)
        unklar.z.ruf(stoerung(100.0), 1_100)
        unklar.z.beenden()
        assertTrue(unklar.fertig.isEmpty())
        assertEquals(1, unklar.weg.size)

        // dieselben zwei Rufe unter dem Wächter: Pulsfolge mit 2 Rufen, nicht verworfen
        val puls = Sammler()
        puls.z.ruf(stoerung(0.0), 1_000, gesperrt)
        puls.z.ruf(stoerung(100.0), 1_100, gesperrt)
        puls.z.beenden()
        assertTrue(puls.weg.isEmpty())
        assertEquals(1, puls.fertig.size)
        assertTrue(puls.fertig[0].pulsfolge)
        assertEquals(2, puls.fertig[0].rufe)
    }

    @Test
    fun nachDemAbschlussFaengtDieZaehlungVonVornAn() {
        val s = Sammler()
        for (i in 0 until 5) s.z.ruf(zwerg(i * 100.0), 1_000L + i * 100, gesperrt)
        s.z.beenden()
        assertTrue(s.fertig[0].pulsfolge)
        // neue Begegnung (die Zeit beginnt wieder bei 0): ein einziger gesperrter Ruf von 11, die 5 alten zählen nicht mit
        for (i in 0 until 10) s.z.ruf(zwerg(i * 100.0), 50_000L + i * 100)
        s.z.ruf(zwerg(1000.0), 51_000L, gesperrt)
        s.z.beenden()
        assertEquals(2, s.fertig.size)
        assertFalse(s.fertig[1].pulsfolge)
        assertEquals("Zwergfledermaus", s.fertig[1].art)
        assertEquals(11, s.fertig[1].rufe)
    }

    // ---------- Startzeit als Double ----------

    @Test
    fun startzeitIstNachZehnStundenNochMillisekundengenau() {
        val spalte0 = 27_000_000L                                  // 10 Stunden bei 192 kHz und HOP 256
        assertEquals(36_000_000.0, Rufanalyse.startMsVon(spalte0), 1e-6)
        val schritt = 256 * 1000.0 / 192_000
        assertEquals(schritt, Rufanalyse.startMsVon(spalte0 + 1) - Rufanalyse.startMsVon(spalte0), 1e-6)
        assertEquals(2 * schritt, Rufanalyse.startMsVon(spalte0 + 3) - Rufanalyse.startMsVon(spalte0 + 1), 1e-6)

        // Folge im Abstand von 2 Spalten (2,67 ms), 1 ms lang: Tastgrad 0,375. Mit Float (Auflösung 4 ms) fielen
        // Abstände von 0 und 4 ms heraus (Tastgrad 0,25 im Median) und der Wächter bliebe stumm.
        val w = Pulswaechter()
        val u = List(60) { w.ruf(ruf(Rufanalyse.startMsVon(spalte0 + 2L * it), 1f, 35f)) }
        assertNull(u[27].neuAbMs)
        assertNotNull(u[28].neuAbMs)
        assertTrue(u[28].gesperrt)
    }

    /** Die einfache Zählung mit innerer Schleife, gegen die die Zählung mit laufender Summe gleiche Werte liefern muss. */
    private fun regelmaessigLangsam(abst: DoubleArray): Double {
        if (abst.size < 4) return 0.0
        val d = abst.sorted()
        val frei = BooleanArray(d.size) { true }
        var gesamt = 0
        repeat(2) {
            var besteZahl = 0; var besteVon = 0; var besteBis = 0
            for (i in d.indices) {
                val ober = maxOf(d[i] * 1.32, d[i] + 4.0)
                var j = i
                while (j < d.size && d[j] <= ober) j++
                var zahl = 0
                for (k in i until j) if (frei[k]) zahl++
                if (zahl > besteZahl) { besteZahl = zahl; besteVon = i; besteBis = j }
            }
            for (k in besteVon until besteBis) frei[k] = false
            gesamt += besteZahl
        }
        return gesamt.toDouble() / d.size
    }

    @Test
    fun regelmaessigkeitMitLaufenderSummeGibtDieselbenWerte() {
        val z = Random(11)
        repeat(300) {
            val n = 4 + z.nextInt(120)
            val breite = 1.0 + z.nextDouble() * 200.0
            val abst = DoubleArray(n) { if (z.nextInt(3) == 0) 5.0 + z.nextDouble() * breite else 100.0 + z.nextDouble() * 12.0 }
            assertEquals("Lauf $it", regelmaessigLangsam(abst), Pulswaechter.regelmaessig(abst), 0.0)
        }
    }

    @Test
    fun regelmaessigkeitToleriertPlusMinusFuenfzehnProzent() {
        // drei Abstände innerhalb von 100 bis 125 ms: eine Häufung
        assertTrue(Pulswaechter.regelmaessig(DoubleArray(99) { doubleArrayOf(100.0, 112.0, 125.0)[it % 3] }) >= 0.95)
        // vier weit auseinander liegende Abstände: höchstens zwei Häufungen zu je einem Viertel
        assertTrue(Pulswaechter.regelmaessig(DoubleArray(100) { doubleArrayOf(100.0, 140.0, 190.0, 260.0)[it % 4] }) < 0.8)
    }

    @Test
    fun sehrDichteGleichmaessigeFolgeRechnetSchnell() {
        // 100 000 Rufe im Abstand von 12 ms (rund 83 je Sekunde, im Fenster rund 416): früher wuchs der Aufwand je Prüfung
        // mit dem Quadrat der Fensterzahl
        val w = Pulswaechter()
        val t0 = System.nanoTime()
        for (i in 0 until 100_000) w.ruf(ruf(i * 12.0, 6f, 23f))
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("100 000 Rufe durch den Wächter: $ms ms")
        assertTrue("$ms ms", ms < 8_000)
    }
}
