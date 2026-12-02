package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class NachtTest {
    private val zone = ZoneId.of("Europe/Vienna")
    private fun ms(tag: Int, h: Int, min: Int = 0) =
        ZonedDateTime.of(2026, 7, tag, h, min, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun listeWirdUmMittagZurueckgesetzt() {
        val n = Nachtliste(zone)
        n.zaehlen("Zwergfledermaus", ms(10, 22))
        n.zaehlen("Zwergfledermaus", ms(10, 23))
        n.zaehlen("Großer Abendsegler", ms(11, 3))
        assertEquals(mapOf("Zwergfledermaus" to 2, "Großer Abendsegler" to 1), n.aktuell(ms(11, 11, 59)))
        // um 12:00 beginnt die nächste Nacht
        assertTrue(n.aktuell(ms(11, 12)).isEmpty())
        n.zaehlen("Mausohr-Art", ms(11, 21))
        assertEquals(mapOf("Mausohr-Art" to 1), n.aktuell(ms(11, 22)))
    }

    @Test
    fun speichernUndLadenUeberstehtNeuerstellen() {
        val n = Nachtliste(zone)
        n.zaehlen("Zwergfledermaus", ms(10, 22))
        n.zaehlen("Mausohr-Art", ms(10, 23))
        n.zaehlen("Zwergfledermaus", ms(10, 23, 30))
        val text = n.speichern()
        val neu = Nachtliste(zone)
        neu.laden(text)
        assertEquals(mapOf("Zwergfledermaus" to 2, "Mausohr-Art" to 1), neu.aktuell(ms(11, 1)))
        // am nächsten Mittag ist die geladene Nacht vorbei
        assertTrue(neu.aktuell(ms(11, 13)).isEmpty())
    }

    @Test
    fun kaputterTextGibtLeereListe() {
        val n = Nachtliste(zone)
        n.laden("kein Datum\n3\tX")
        assertTrue(n.aktuell(ms(10, 22)).isEmpty())
        n.laden(null)
        assertEquals("", Nachtliste(zone).speichern())
    }

    @Test
    fun aufraeumenLaesstLaufendeUndJungeDateienStehen() {
        val jetzt = 1_000_000_000L
        val dateien = mapOf(
            "alt-ohne-zeile.wav" to jetzt - 120_000,
            "alt-mit-zeile.wav" to jetzt - 120_000,
            "laufende-begegnung.wav" to jetzt - 3_600_000,   // läuft schon lange: bleibt trotzdem
            "gerade-geschrieben.wav" to jetzt - 5_000,
        )
        val weg = Logbuch.zuLoeschen(dateien, behalten = setOf("alt-mit-zeile.wav"), laufend = setOf("laufende-begegnung.wav"), jetzt = jetzt)
        assertEquals(setOf("alt-ohne-zeile.wav"), weg)
    }

    @Test
    fun infoPruefung() {
        val gut = GeraeteInfo(1, 16, 252, 192_000, 3_072_000)
        assertNull(GeraeteInfo.pruefen(gut))
        assertNotNull(GeraeteInfo.pruefen(gut.copy(abtastrate = 96_000)))
        assertNotNull(GeraeteInfo.pruefen(gut.copy(werteJeBlock = 128)))
        assertNotNull(GeraeteInfo.pruefen(gut.copy(bits = 24)))
        assertNotNull(GeraeteInfo.pruefen(gut.copy(version = 2)))
    }

    /** Die Antwort, wie sie die Firmware schickt (firmware/main.c, FM_REQ_INFO), muss durchgehen. */
    @Test
    fun infoAntwortDerFirmwareWirdAngenommen() {
        val antwort = byteArrayOf(
            'F'.code.toByte(), 'L'.code.toByte(), 'D'.code.toByte(), 'M'.code.toByte(),
            1, 16, 252.toByte(), 0,
            0x00, 0xEE.toByte(), 0x02, 0x00,          // 192 000 Hz, Little Endian
            0x00, 0xE0.toByte(), 0x2E, 0x00,          // 3 072 000 Hz
        )
        assertNull(GeraeteInfo.problem(antwort, 16))
        assertNotNull(GeraeteInfo.problem(antwort, 8))                       // zu kurz gelesen
        assertNotNull(GeraeteInfo.problem(ByteArray(16), 16))                // falsche Kennung
        antwort[8] = 0x00; antwort[9] = 0x77; antwort[10] = 0x01             // 96 000 Hz
        assertNotNull(GeraeteInfo.problem(antwort, 16))
    }
}
