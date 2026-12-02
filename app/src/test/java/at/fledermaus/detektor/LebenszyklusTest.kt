package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reine Logik zu Hintergrunddienst, Meldungen und START-Wiederholung (ohne Android). */
class LebenszyklusTest {

    private val s = 1_000_000_000L

    @Test
    fun startWirdNurWiederholtWennWirklichNichtsKommt() {
        // Daten fließen: nie
        assertFalse(UsbQuelle.startWiederholen(10 * s, 10 * s - 100_000_000L, 0))
        // erst 1,9 s Stille: noch nicht
        assertFalse(UsbQuelle.startWiederholen(10 * s, 10 * s - 19 * s / 10, 0))
        // über 2 s Stille, letzter START lange her: ja
        assertTrue(UsbQuelle.startWiederholen(10 * s, 7 * s, 0))
        // über 2 s Stille, aber der letzte START ist erst 1 s her: noch nicht
        assertFalse(UsbQuelle.startWiederholen(10 * s, 7 * s, 9 * s))
        // und danach alle 2 s weiter (die Meldung „Keine Daten“ ändert daran nichts)
        assertTrue(UsbQuelle.startWiederholen(12_100_000_000L, 7 * s, 10 * s))
    }

    @Test
    fun stoppVorStartForegroundWirdAufgeschoben() {
        val z = DienstZustand()
        z.startAngefordert()
        assertTrue(z.startet)
        assertFalse(z.stoppAngefordert())   // stopService jetzt wäre ein Absturz
        assertFalse(z.laeuft)
        assertTrue(z.vordergrund(true))     // Dienst soll sich nach startForeground selbst beenden
        assertFalse(z.laeuft)
        assertFalse(z.startet)
    }

    @Test
    fun neuerStartNimmtStoppwunschZurueck() {
        val z = DienstZustand()
        z.startAngefordert()
        z.stoppAngefordert()
        z.startAngefordert()                // Start, Stopp, Start hintereinander: es soll laufen
        assertFalse(z.vordergrund(true))
        assertTrue(z.laeuft)
        assertTrue(z.startet)               // zweiter Start noch unterwegs
        assertFalse(z.vordergrund(true))
        assertFalse(z.startet)
        assertTrue(z.laeuft)
    }

    @Test
    fun stoppWartetAufAlleStarts() {
        val z = DienstZustand()
        z.startAngefordert()
        z.startAngefordert()
        z.stoppAngefordert()
        assertFalse(z.vordergrund(true))    // erster Start fertig, zweiter noch unterwegs
        assertTrue(z.vordergrund(true))     // jetzt darf der Stopp nachgeholt werden
        assertFalse(z.laeuft)
    }

    @Test
    fun stoppOhneStartGehtSofort() {
        val z = DienstZustand()
        assertTrue(z.stoppAngefordert())
        z.startAngefordert()
        assertTrue(z.vordergrund(false).also { assertFalse(z.laeuft) })
        assertFalse(z.startet)              // gescheiterter Start hängt nicht fest
        assertTrue(z.stoppAngefordert())
    }

    @Test
    fun laeuftBisOnDestroy() {
        val z = DienstZustand()
        z.startAngefordert()
        assertFalse(z.vordergrund(true))
        assertTrue(z.laeuft)
        assertTrue(z.stoppAngefordert())    // läuft schon: stopService ist sicher
        z.beendet()
        assertFalse(z.laeuft)
    }

    @Test
    fun zerstoertWaehrendStartUnterwegsHinterlaesstNichts() {
        val z = DienstZustand()
        z.startAngefordert()
        z.startAngefordert()
        assertFalse(z.stoppAngefordert())
        z.beendet()    // Android verwirft die wartenden Starts
        assertFalse(z.startet)
        assertTrue(z.stoppAngefordert())
    }

    @Test
    fun abgelehnterStartHinterlaesstNichts() {
        val z = DienstZustand()
        z.startAngefordert()
        z.startAbgelehnt()
        assertFalse(z.startet)
        assertFalse(z.laeuft)
    }

    private class Uhr { var ms = 0L }

    @Test
    fun meldungenSindJeHerkunftGetrennt() {
        val u = Uhr()
        val m = Meldungen { u.ms }
        m.setzen(Meldungen.Von.TON, "Ton fällt aus")
        u.ms = 1
        m.setzen(Meldungen.Von.QUELLE, "Keine Daten")
        assertEquals("Keine Daten", m.aktuell())
        m.setzen(Meldungen.Von.QUELLE, null)   // „es kommen wieder Daten“
        assertEquals("Ton fällt aus", m.aktuell())
        m.setzen(Meldungen.Von.TON, null)
        assertNull(m.aktuell())
    }

    @Test
    fun meldungenDerAppLaufenAb() {
        val u = Uhr()
        val m = Meldungen { u.ms }
        m.setzen(Meldungen.Von.QUELLE, "Keine Daten")
        u.ms = 100
        m.setzen(Meldungen.Von.APP, "Abgesteckt", 5_000)
        assertEquals("Abgesteckt", m.aktuell())
        u.ms = 5_099
        assertEquals("Abgesteckt", m.aktuell())
        u.ms = 5_100
        assertEquals("Keine Daten", m.aktuell())   // die der Quelle gilt weiter, solange sie läuft
    }

    @Test
    fun beimStoppenLaufenAlleMeldungenAb() {
        val u = Uhr()
        val m = Meldungen { u.ms }
        m.setzen(Meldungen.Von.QUELLE, "Gerät antwortet nicht")
        m.setzen(Meldungen.Von.APP, "Zuhören beendet", 2_000)
        u.ms = 1_000
        m.befristen(10_000)
        u.ms = 10_999
        assertEquals("Gerät antwortet nicht", m.aktuell())
        u.ms = 11_000
        assertNull(m.aktuell())
    }

    @Test
    fun leerenNimmtAllesWeg() {
        val m = Meldungen { 0 }
        m.setzen(Meldungen.Von.QUELLE, "a")
        m.setzen(Meldungen.Von.TON, "b")
        m.leeren()
        assertNull(m.aktuell())
    }
}
