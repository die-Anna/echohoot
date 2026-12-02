package at.fledermaus.detektor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class LogTest {

    // Rufe mit typischen Merkmalen (lauteste Frequenz, Dauer, Bandbreite, Endfrequenz)
    private fun zwerg(khz: Float = 46f) = Ruf(0.0, 6f, khz + 10, khz - 1, khz, 10f, 30f)
    private fun abendsegler() = Ruf(0.0, 18f, 24f, 19.5f, 20f, 5f, 30f)
    private fun mausohr() = Ruf(0.0, 3f, 80f, 30f, 45f, 50f, 30f)
    private fun stoerung() = Ruf(0.0, 1f, 70f, 70f, 70f, 0f, 30f)

    private class Sammler {
        val fertig = ArrayList<LogEintrag>()
        val weg = ArrayList<LogEintrag>()
        var begonnen = 0
        val z = Begegnungszaehler(
            pauseMs = 10_000,
            begonnen = { begonnen++; Zusatz(48.2, 16.37, 12f, "$it.wav") },
            beendet = { fertig.add(it) },
            verworfen = { weg.add(it) },
        )
    }

    @Test
    fun rufeEinerArtSindEineBegegnung() {
        val s = Sammler()
        s.z.ruf(zwerg(46f), 1_000)
        s.z.ruf(zwerg(47f), 1_100)
        s.z.ruf(zwerg(45f), 5_000)
        s.z.pruefen(14_000)                               // noch innerhalb der Pause
        assertTrue(s.fertig.isEmpty())
        s.z.pruefen(15_001)
        assertEquals(1, s.fertig.size)
        val e = s.fertig[0]
        assertEquals("Zwergfledermaus", e.art)
        assertEquals(3, e.rufe)
        assertTrue(e.sicherheit > 0.5f)
        assertEquals(46f, e.kHz, 1e-6f)                    // Median
        assertEquals(1_000, e.beginn)
        assertEquals(5_000, e.ende)
        assertEquals("1000.wav", e.aufnahme)
        assertEquals(48.2, e.breite!!, 1e-9)
        assertEquals(1, s.begonnen)
    }

    @Test
    fun artwechselTrenntSofort() {
        // so kam es in der Demo vor: die Anzeige zeigt noch die alte Art, die Rufe sind schon andere
        val s = Sammler()
        for (i in 0 until 10) s.z.ruf(zwerg(), 1_000L + 95 * i)
        for (i in 0 until 6) s.z.ruf(mausohr(), 2_000L + 75 * i)
        s.z.beenden()
        assertEquals(listOf("Zwergfledermaus" to 10, "Mausohr-Art" to 6), s.fertig.map { it.art to it.rufe })
        assertEquals(2_000, s.fertig[1].beginn)
        assertEquals(1_000L + 95 * 9, s.fertig[0].ende)
        assertTrue(s.fertig[1].id > s.fertig[0].id)
        assertEquals(2, s.begonnen)
    }

    @Test
    fun einzelnerAusreisserTrenntNicht() {
        val s = Sammler()
        for (i in 0 until 5) s.z.ruf(zwerg(), 1_000L + 100 * i)
        s.z.ruf(abendsegler(), 1_500)
        for (i in 0 until 5) s.z.ruf(zwerg(), 1_600L + 100 * i)
        s.z.beenden()
        assertEquals(1, s.fertig.size)
        assertEquals("Zwergfledermaus", s.fertig[0].art)
        assertEquals(11, s.fertig[0].rufe)
    }

    @Test
    fun wenigeUnklareRufeWerdenVerworfen() {
        val s = Sammler()
        s.z.ruf(stoerung(), 1_000)
        s.z.ruf(stoerung(), 1_100)
        s.z.beenden()
        assertTrue(s.fertig.isEmpty())
        assertEquals(1, s.weg.size)

        repeat(3) { s.z.ruf(stoerung(), 20_000L + it) }
        s.z.beenden()
        assertEquals(1, s.fertig.size)
        assertNull(s.fertig[0].art)
    }

    // Ruf, den Zwergfledermaus und Mückenfledermaus beide mit genau 1,0 bewerten (Gleichstand)
    private fun zwergOderMuecke() = Ruf(0.0, 6f, 61f, 50f, 51f, 10f, 30f)

    // Ruf knapp über der Grenze: Mückenfledermaus 1,0, Zwergfledermaus rund 0,89 (Vorsprung unter 0,5)
    private fun kaumMuecke() = Ruf(0.0, 6f, 61.5f, 50.5f, 51.5f, 10f, 30f)

    @Test
    fun knappBesserePassungTeiltNicht() {
        // Die Vorbedingung: die Mückenfledermaus ist beste Art, aber nur um wenig besser als die Zwergfledermaus.
        // (Nach der alten Regel „vier Rufe hintereinander zu einer anderen Art“ wäre hier geteilt worden.)
        val b = Arten.bewerten(kaumMuecke())
        assertEquals("Mückenfledermaus", b[0].first.name)
        assertEquals("Zwergfledermaus", b[1].first.name)
        assertTrue(b[0].second - b[1].second in 0.01f..0.4f)
        assertTrue(b[0].second >= Rufanalyse.MIN_PASSUNG)

        val s = Sammler()
        for (i in 0 until 10) s.z.ruf(zwerg(), 1_000L + 95 * i)
        for (i in 0 until 6) s.z.ruf(kaumMuecke(), 2_000L + 75 * i)
        s.z.beenden()
        assertEquals(listOf("Zwergfledermaus" to 16), s.fertig.map { it.art to it.rufe })
        assertEquals(1, s.begonnen)
    }

    @Test
    fun gleichstandGewinntDieArtVonDerListe() {
        val b = Arten.bewerten(zwergOderMuecke())
        assertEquals(b[0].second, b[1].second, 0f)          // wirklich genau gleich
        val s = Sammler()
        for (i in 0 until 5) s.z.ruf(zwergOderMuecke(), 1_000L + 100 * i)
        s.z.beenden()
        assertEquals(1, s.fertig.size)
        // Zwergfledermaus steht in Arten.alle vor der Mückenfledermaus
        assertEquals(Arten.alle[0].name, s.fertig[0].art)
        assertEquals("Zwergfledermaus", s.fertig[0].art)
        assertEquals(0.5f, s.fertig[0].sicherheit, 1e-6f)    // Anteil an der Summe beider Arten
    }

    @Test
    fun medianAusDemHistogrammAufZehntelKHzGenau() {
        val s = Sammler()
        // 11 Rufe von 43,0 bis 46,7 kHz in Schritten zu 0,37; die meisten wandern in die laufenden Summen
        for (i in 0 until 11) s.z.ruf(zwerg(43f + 0.37f * i), 1_000L + 100 * i)
        s.z.beenden()
        assertEquals(1, s.fertig.size)
        assertEquals(11, s.fertig[0].rufe)
        assertEquals(43f + 0.37f * 5, s.fertig[0].kHz, 0.1f)
    }

    @Test
    fun sehrLangeBegegnungLaeuftSchnell() {
        // Früher: Neuauswertung aller Rufe bei jedem Ruf, für 300 000 Rufe Stunden. Jetzt: einige 100 ms.
        // Grobe Schranke, damit der Test auf einem ausgelasteten Rechner nicht flackert.
        val s = Sammler()
        val t0 = System.nanoTime()
        for (i in 0 until 300_000) {
            s.z.ruf(Ruf(i * 12.0, 6f, 25f, 21f, 22f + (i % 7) * 0.5f, 3f, 30f), 1_800_000_000_000L + i * 12L)
        }
        s.z.beenden()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(1, s.fertig.size)
        assertEquals(300_000, s.fertig[0].rufe)
        assertTrue("dauerte $ms ms", ms < 10_000)
    }

    @Test
    fun aufnahmeNurMitGenugFreiemSpeicher() {
        assertTrue(Aufnahme.platzReicht(200_000_000L))
        assertTrue(Aufnahme.platzReicht(5_000_000_000L))
        assertFalse(Aufnahme.platzReicht(199_999_999L))
        assertFalse(Aufnahme.platzReicht(0L))
        // der Hinweis kommt nur einmal je Sitzung
        assertTrue(Aufnahme.platzHinweisFaellig())
        assertFalse(Aufnahme.platzHinweisFaellig())
    }

    @Test
    fun wavHinUndZurueck() {
        val f = File.createTempFile("test", ".wav")
        try {
            val pcm = ShortArray(1000) { (it * 37 - 16000).toShort() }
            Wav.schreiben(f, pcm, 192_000)
            assertEquals(44L + 2000, f.length())
            val (zurueck, rate) = Wav.lesen(f)
            assertEquals(192_000, rate)
            assertArrayEquals(pcm, zurueck)
        } finally {
            f.delete()
        }
    }

    @Test
    fun csvMitStrichpunktUndDezimalkomma() {
        val zone = ZoneId.of("Europe/Vienna")
        val beginn = ZonedDateTime.of(2026, 7, 3, 21, 45, 0, 0, zone).toInstant().toEpochMilli()
        val csv = Csv.erzeugen(
            listOf(LogEintrag(beginn, beginn, beginn + 60_000, "Zwergfledermaus", "Pipistrellus pipistrellus",
                0.83f, 12, 46.5f, 48.208176, 16.373819, 8f, "x.wav", stufe = 2)),
            zone,
        )
        assertTrue(csv.startsWith("﻿Beginn;"))
        // Spalte „Sicherheit“ ohne Prozentzeichen, mit dem Wort; Zahl und Reihenfolge der Spalten sonst wie bisher
        assertEquals(
            "Beginn;Ende;Art;Latein;Sicherheit;Rufe;Frequenz kHz;Breite;Länge;Genauigkeit m;Aufnahme",
            csv.lines()[0].removePrefix("\uFEFF").trimEnd('\r'),
        )
        val zeile = csv.lines()[1]
        assertEquals(
            "2026-07-03 21:45:00;2026-07-03 21:46:00;Zwergfledermaus;Pipistrellus pipistrellus;ziemlich sicher;12;46,5;48,208176;16,373819;8;x.wav",
            zeile.trimEnd('\r'),
        )
    }

    @Test
    fun csvEinerPulsfolgeHatKeineArtKeinWort() {
        val zone = ZoneId.of("Europe/Vienna")
        val beginn = ZonedDateTime.of(2026, 8, 20, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        val csv = Csv.erzeugen(
            listOf(
                LogEintrag(beginn, beginn, beginn + 30_000, null, null, 0f, 3000, 33.4f, pulsfolge = true),
                LogEintrag(beginn + 1, beginn + 60_000, beginn + 70_000, null, null, 0f, 5, 40f),
            ),
            zone,
        )
        val zeilen = csv.lines().map { it.trimEnd('\r') }
        // Art = „Pulsfolge“, Latein und Sicherheit (das Wort) leer
        assertEquals("2026-08-20 22:00:00;2026-08-20 22:00:30;Pulsfolge;;;3000;33,4;;;;", zeilen[1])
        // eine Begegnung mit unklarer Art bleibt „unklar“, ohne Wort
        assertEquals("2026-08-20 22:01:00;2026-08-20 22:01:10;unklar;;;5;40,0;;;;", zeilen[2])
    }

    @Test
    fun csvNenntAlleDreiWoerterUndLaesstAlteEintraegeLeer() {
        val zone = ZoneId.of("Europe/Vienna")
        val b = ZonedDateTime.of(2026, 8, 20, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        fun e(i: Int, stufe: Int?) = LogEintrag(b + i, b + i * 1000L, b + i * 1000L + 500, "Mausohr-Art", "Myotis", 0.9f, 7, 45f, stufe = stufe)
        val csv = Csv.erzeugen(listOf(e(0, 2), e(1, 1), e(2, 0), e(3, null)), zone)
        val sicherheit = csv.lines().drop(1).filter { it.isNotEmpty() }.map { it.split(';')[4] }
        // die Rufzahl 7 steht erst danach (Spalte 5): die Prozentzahl 90 darf nirgends vorkommen
        assertEquals(listOf("ziemlich sicher", "wahrscheinlich", "vielleicht", ""), sicherheit)
        assertTrue(csv.lines().none { it.contains(";90;") })
    }

    @Test
    fun artOderNenntPulsfolgeStattUnklar() {
        val p = LogEintrag(1, 1, 2, null, null, 0f, 40, 30f, pulsfolge = true)
        val u = LogEintrag(2, 1, 2, null, null, 0f, 40, 30f)
        val a = LogEintrag(3, 1, 2, "Zwergfledermaus", "Pipistrellus pipistrellus", 0.8f, 40, 46f)
        assertEquals("Pulsfolge", p.artOder("Art unklar"))
        assertEquals("Art unklar", u.artOder("Art unklar"))
        assertEquals("Zwergfledermaus", a.artOder("Art unklar"))
    }

    @Test
    fun nachtGehtVonMittagBisMittag() {
        val zone = ZoneId.of("Europe/Vienna")
        fun ms(t: Int, h: Int) = ZonedDateTime.of(2026, 11, t, h, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 11, 18), LogActivity.nachtVon(ms(18, 22), zone))
        assertEquals(LocalDate.of(2026, 11, 18), LogActivity.nachtVon(ms(19, 3), zone))
        assertEquals(LocalDate.of(2026, 11, 19), LogActivity.nachtVon(ms(19, 13), zone))
        assertEquals("Nacht vom 18. auf 19.11.2026", LogActivity.nachtText(LocalDate.of(2026, 11, 18)))
        assertEquals("Nacht vom 30.11. auf 1.12.2026", LogActivity.nachtText(LocalDate.of(2026, 11, 30)))
    }

    @Test
    fun dreiRufeAndererArtTrennenNichtVierTrennen() {
        // genau WECHSEL_RUFE (4) Rufe einer anderen Art trennen, drei nicht
        val drei = Sammler()
        for (i in 0 until 10) drei.z.ruf(zwerg(), 1_000L + 95 * i)
        for (i in 0 until 3) drei.z.ruf(mausohr(), 2_000L + 75 * i)
        for (i in 0 until 6) drei.z.ruf(zwerg(), 2_300L + 95 * i)
        drei.z.beenden()
        assertEquals(listOf("Zwergfledermaus" to 19), drei.fertig.map { it.art to it.rufe })

        val vier = Sammler()
        for (i in 0 until 10) vier.z.ruf(zwerg(), 1_000L + 95 * i)
        for (i in 0 until 4) vier.z.ruf(mausohr(), 2_000L + 75 * i)
        vier.z.beenden()
        assertEquals(listOf("Zwergfledermaus" to 10, "Mausohr-Art" to 4), vier.fertig.map { it.art to it.rufe })
    }

    @Test
    fun standardPauseIstZehnSekunden() {
        val fertig = ArrayList<LogEintrag>()
        val z = Begegnungszaehler(begonnen = { Zusatz() }, beendet = { fertig.add(it) })
        z.ruf(zwerg(), 1_000)
        z.pruefen(10_999)
        assertTrue(fertig.isEmpty())
        z.pruefen(11_001)
        assertEquals(1, fertig.size)
    }

    @Test
    fun hinweisZumStandortErstNachDerErstenFrage() {
        val hinweis = "Ort speichern (Standort nicht erlaubt: in den Handy-Einstellungen freigeben)"
        // erlaubt: nie ein Hinweis
        assertEquals("Ort speichern", LogActivity.ortText(erlaubt = true, gefragt = true))
        assertEquals("Ort speichern", LogActivity.ortText(erlaubt = true, gefragt = false))
        // noch nie gefragt: Die App fragt beim ersten Zuhören selbst, darum kein Hinweis
        assertEquals("Ort speichern", LogActivity.ortText(erlaubt = false, gefragt = false))
        // gefragt und nichts bekommen: Jetzt hilft nur der Weg über die Handy-Einstellungen
        assertEquals(hinweis, LogActivity.ortText(erlaubt = false, gefragt = true))
    }
}
