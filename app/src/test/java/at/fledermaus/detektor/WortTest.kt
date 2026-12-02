package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Die drei Wörter für Anzeige und Log aus einer Regel (Durchsicht 2, Entscheidung 15).
 * Die Rufe sind erfunden (Modellwerte), die Klassen sind die echten der App.
 */
class WortTest {

    // Rufe mit typischen Merkmalen (lauteste Frequenz, Dauer, Bandbreite, Endfrequenz), Zwergfledermaus passt mit 1,0
    private fun zwerg(start: Double) = Ruf(start, 6f, 56f, 45f, 46f, 10f, 30f)

    /** Zwergfledermaus mit zu kurzer Dauer: passt nur zu rund 0,6 */
    private fun zwergKurz(start: Double, dauer: Float = 2.5f) = Ruf(start, dauer, 56f, 45f, 46f, 10f, 30f)

    private fun stoerung(start: Double) = Ruf(start, 1f, 70f, 70f, 70f, 0f, 30f)

    private fun folge(n: Int, abstandMs: Double, von: Double = 0.0, ruf: (Double) -> Ruf = ::zwerg) =
        (0 until n).map { ruf(von + it * abstandMs) }

    private class Beide(val anzeige: Erkennung, val log: LogEintrag)

    /** Dieselben Rufe durch die Anzeige-Rechnung ([Rufanalyse]) und durch den Begegnungszähler (Log). */
    private fun beide(rufe: List<Ruf>): Beide {
        var letzte: Erkennung? = null
        val analyse = Rufanalyse { letzte = it }
        for (r in rufe) analyse.melden(r)
        val log = ArrayList<LogEintrag>()
        val z = Begegnungszaehler(begonnen = { Zusatz() }, beendet = { log.add(it) }, verworfen = { log.add(it) })
        for (r in rufe) z.ruf(r, 1_800_000_000_000L + r.startMs.toLong())
        z.beenden()
        assertEquals(1, log.size)
        return Beide(letzte!!, log[0])
    }

    @Test
    fun regelAufDenGrenzenIstZiemlichSicher() {
        assertEquals(Wortregel.ZIEMLICH_SICHER, Wortregel.stufe(0.75f, 0.6f, 3))
        assertEquals(Wortregel.ZIEMLICH_SICHER, Wortregel.stufe(1f, 0f, 100))
    }

    @Test
    fun regelPassungKnappDarunterIstWahrscheinlich() =
        assertEquals(Wortregel.WAHRSCHEINLICH, Wortregel.stufe(0.7499f, 0.6f, 3))

    @Test
    fun regelZweiteKnappDarueberIstWahrscheinlich() =
        assertEquals(Wortregel.WAHRSCHEINLICH, Wortregel.stufe(0.75f, 0.6001f, 3))

    @Test
    fun regelZweiSuchrufeSindNochNichtZiemlichSicher() {
        assertEquals(Wortregel.WAHRSCHEINLICH, Wortregel.stufe(0.95f, 0.1f, 2))
        assertEquals(Wortregel.WAHRSCHEINLICH, Wortregel.stufe(1f, 0f, 1))
    }

    @Test
    fun regelWahrscheinlichAbPassung055() {
        assertEquals(Wortregel.WAHRSCHEINLICH, Wortregel.stufe(0.55f, 1f, 1))
        assertEquals(Wortregel.VIELLEICHT, Wortregel.stufe(0.5499f, 0f, 9))
    }

    @Test
    fun regelOhneSuchrufIstVielleicht() {
        assertEquals(Wortregel.VIELLEICHT, Wortregel.stufe(0.9f, 0f, 0))
        assertEquals(Wortregel.VIELLEICHT, Wortregel.stufe(0f, 0f, 0))
    }

    @Test
    fun woerterImWortlaut() {
        assertEquals("ziemlich sicher", Wortregel.wort(2))
        assertEquals("wahrscheinlich", Wortregel.wort(1))
        assertEquals("vielleicht", Wortregel.wort(0))
    }

    @Test
    fun anzeigeUndLogGebenFuerDieselbeFolgeDasselbeWort() {
        data class Fall(val name: String, val rufe: List<Ruf>, val stufe: Int?)
        val faelle = listOf(
            Fall("viele gute Rufe", folge(25, 95.0), Wortregel.ZIEMLICH_SICHER),
            Fall("drei gute Rufe", folge(3, 95.0), Wortregel.ZIEMLICH_SICHER),
            Fall("zwei gute Rufe", folge(2, 95.0), Wortregel.WAHRSCHEINLICH),
            Fall("ein Ruf", folge(1, 95.0), Wortregel.WAHRSCHEINLICH),
            Fall("mäßige Passung", folge(20, 95.0, ruf = ::zwergKurz), Wortregel.WAHRSCHEINLICH),
            Fall("schwache Passung", folge(20, 95.0) { zwergKurz(it, 2.2f) }, Wortregel.VIELLEICHT),
            Fall("kaum Passung", folge(20, 95.0) { zwergKurz(it, 1.9f) }, null),
            Fall("keine Art", folge(8, 95.0, ruf = ::stoerung), null),
        )
        for (f in faelle) {
            val b = beide(f.rufe)
            assertEquals("${f.name}: Art", b.anzeige.art?.name, b.log.art)
            assertEquals("${f.name}: Wort in der Anzeige", f.stufe, b.anzeige.stufe)
            assertEquals("${f.name}: Wort im Log", f.stufe, b.log.stufe)
        }
    }

    @Test
    fun fangversuchDruecktDasWortNicht() {
        // 20 Suchrufe, dann 40 dichte kurze Rufe im Abstand von 8 ms (unter 25 ms), die zu keiner Art gut passen
        val rufe = folge(20, 95.0) + folge(40, 8.0, von = 1_900.0) { zwergKurz(it, 2f) }
        val alle = rufe.map { r -> Arten.bewerten(r).first { it.first === Arten.alle[0] }.second }
        assertTrue("Vorbedingung: über alle Rufe passt die Art nur mit ${alle.average()}", alle.average() < 0.55)
        val b = beide(rufe)
        assertEquals("Zwergfledermaus", b.anzeige.art?.name)
        assertEquals(Wortregel.ZIEMLICH_SICHER, b.anzeige.stufe)
        assertEquals(Wortregel.ZIEMLICH_SICHER, b.log.stufe)
        assertEquals(60, b.log.rufe)
    }

    @Test
    fun gleichstandInDerAnzeigeGewinntDieArtVonDerListe() {
        // Ruf, den Zwergfledermaus und Mückenfledermaus beide mit genau 1,0 bewerten
        val r = { s: Double -> Ruf(s, 6f, 61f, 50f, 51f, 10f, 30f) }
        val b = beide(folge(5, 100.0, ruf = r))
        assertEquals(Arten.alle[0].name, b.anzeige.art?.name)
        assertEquals("Zwergfledermaus", b.anzeige.art?.name)
        assertEquals(b.log.art, b.anzeige.art?.name)
    }

    @Test
    fun keinWortBeiUnklarerArtUndPulsfolge() {
        val z = ArrayList<LogEintrag>()
        val s = Begegnungszaehler(begonnen = { Zusatz() }, beendet = { z.add(it) })
        // unklar
        for (i in 0 until 4) s.ruf(stoerung(i * 95.0), 1_000L + 95 * i)
        s.beenden()
        // Pulsfolge: alle Rufe unter dem Wächter
        for (i in 0 until 6) s.ruf(zwerg(10_000.0 + i * 95), 50_000L + 95 * i, Pulswaechter.Urteil(gesperrt = true))
        s.beenden()
        // gute Begegnung
        for (i in 0 until 6) s.ruf(zwerg(20_000.0 + i * 95), 90_000L + 95 * i)
        s.beenden()
        assertEquals(3, z.size)
        assertNull(z[0].art); assertNull(z[0].stufe); assertNull(z[0].wort())
        assertTrue(z[1].pulsfolge); assertNull(z[1].stufe); assertNull(z[1].wort())
        assertEquals("Zwergfledermaus", z[2].art)
        assertEquals(Wortregel.ZIEMLICH_SICHER, z[2].stufe)
        assertEquals("ziemlich sicher", z[2].wort())
    }

    @Test
    fun eintragOhneStufeZeigtKeinWort() {
        // so sieht ein Eintrag aus einer älteren App-Fassung aus: Art da, Sicherheit da, Stufe fehlt
        val alt = LogEintrag(1, 1, 2, "Zwergfledermaus", "Pipistrellus pipistrellus", 0.8f, 40, 46f)
        assertNull(alt.stufe)
        assertNull(alt.wort())
        val neu = alt.copy(stufe = 1)
        assertEquals("wahrscheinlich", neu.wort())
    }

    @Test
    fun suchrufZaehltAuchNachEinerNeuenQuelle() {
        // Die erste Quelle endete bei 1000 ms. Die zweite beginnt wieder bei 0: drei Rufe im Abstand von 10 ms,
        // nur der erste ist ein Suchruf (n25 = 1, also höchstens „wahrscheinlich“, nicht „vielleicht“).
        val z = ArrayList<LogEintrag>()
        val s = Begegnungszaehler(begonnen = { Zusatz() }, beendet = { z.add(it) })
        for (i in 0 until 4) s.ruf(zwerg(100.0 + i * 300), 1_000L + 300 * i)
        s.beenden()
        for (i in 0 until 3) s.ruf(zwerg(10.0 + i * 10), 100_000L + 10 * i)
        s.beenden()
        assertEquals(2, z.size)
        assertEquals(Wortregel.WAHRSCHEINLICH, z[1].stufe)
    }

    @Test
    fun bisherTextMitEinemUndMehrerenRufen() {
        assertEquals("", Nachtliste.bisherText(emptyMap()))
        assertEquals("Bisher: Zwergfledermaus (312\u00A0Rufe)", Nachtliste.bisherText(mapOf("Zwergfledermaus" to 312)))
        assertEquals("Bisher: Mausohr-Art (1\u00A0Ruf)", Nachtliste.bisherText(mapOf("Mausohr-Art" to 1)))
        assertEquals(
            "Bisher: Zwergfledermaus (2\u00A0Rufe), Mausohr-Art (1\u00A0Ruf)",
            Nachtliste.bisherText(linkedMapOf("Zwergfledermaus" to 2, "Mausohr-Art" to 1)),
        )
        assertEquals("Bisher: x (0\u00A0Rufe)", Nachtliste.bisherText(mapOf("x" to 0)))
    }

    @Test
    fun suchrufGrenzeBei25Millisekunden() {
        // vier gute Rufe im Abstand von genau 25 ms: jeder ist ein Suchruf (Abstand mindestens SUCH_MS)
        for (b in listOf(beide(folge(4, 25.0)), beide(folge(4, 30.0)))) {
            assertEquals(Wortregel.ZIEMLICH_SICHER, b.anzeige.stufe)
            assertEquals(Wortregel.ZIEMLICH_SICHER, b.log.stufe)
        }
        // im Abstand von 24 ms ist nur der erste ein Suchruf: höchstens „wahrscheinlich“
        val b = beide(folge(4, 24.0))
        assertEquals(Wortregel.WAHRSCHEINLICH, b.anzeige.stufe)
        assertEquals(Wortregel.WAHRSCHEINLICH, b.log.stufe)
    }

    @Test
    fun zweiteArtDruecktDasWortInAnzeigeUndLog() {
        // Mückenfledermaus 1,0, Zwergfledermaus rund 0,89: die zweite Art liegt über SICHER_ZWEITE, also nur „wahrscheinlich“
        val knapp = { s: Double -> Ruf(s, 6f, 61.5f, 50.5f, 51.5f, 10f, 30f) }
        val b = beide(folge(16, 95.0, ruf = knapp))
        assertEquals("Mückenfledermaus", b.anzeige.art?.name)
        assertEquals("Mückenfledermaus", b.log.art)
        assertEquals(Wortregel.WAHRSCHEINLICH, b.anzeige.stufe)
        assertEquals(Wortregel.WAHRSCHEINLICH, b.log.stufe)
    }

    @Test
    fun anzeigeZaehltNurDieRufeDerLetztenDreiSekunden() {
        // 40 Rufe im Abstand von 100 ms (0 bis 3900 ms): im Fenster liegen die ab 900 ms, also 31
        var letzte: Erkennung? = null
        val analyse = Rufanalyse { letzte = it }
        for (r in folge(40, 100.0)) analyse.melden(r)
        assertEquals(31, letzte!!.rufe)
    }
}
