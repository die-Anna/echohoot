package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * Artenliste nach Durchsicht 2, Entscheidung 16 (fachlich-A1, fachlich-A5, fachlich-N1, fachlich-N4):
 * Die Große Hufeisennase ist entfernt (das Mikrofon reicht nur bis etwa 80 kHz, sie ruft darüber), zwei
 * Foto-Beschriftungen sind berichtigt. Dazu: Ein Störton zwischen 70 und 90 kHz ergibt keine Art.
 */
class ArtenTest {

    @Test
    fun hufeisennaseGibtEsNichtMehr() {
        assertEquals(8, Arten.alle.size)
        assertNull(Arten.nachName("Große Hufeisennase"))
        assertTrue(Arten.alle.none { it.latein.contains("Rhinolophus") || it.wikipedia.contains("Hufeisen") })
        assertTrue(Arten.alle.none { it.foto.datei.contains("Hufeisen") || it.foto.zeigt.contains("Hufeisen") })
        // Jede Art hat ein eigenes Foto und einen eigenen Namen
        assertEquals(Arten.alle.size, Arten.alle.map { it.foto.bild }.toSet().size)
        assertEquals(Arten.alle.size, Arten.alle.map { it.name }.toSet().size)
    }

    @Test
    fun keineArtLiegtUeberDerReichweiteDesMikrofons() {
        // Das Mikrofon reicht bis etwa 80 kHz: Kein Fenster der Lautesten Frequenz darf darüber liegen.
        assertTrue(Arten.alle.all { it.fMaxE.endInclusive <= 70f })
    }

    @Test
    fun fotoBeschriftungenStimmen() {
        val alpen = Arten.nachName("Alpenfledermaus")!!
        assertEquals("Alpenfledermaus", alpen.foto.zeigt)
        assertTrue(alpen.foto.nachweis, !alpen.foto.nachweis.contains("Zeichnung"))
        // Nur die Beschriftung unter dem Foto heißt Großes Mausohr, der Artname der Erkennung bleibt
        val maus = Arten.nachName("Mausohr-Art")!!
        assertEquals("Großes Mausohr", maus.foto.zeigt)
        assertEquals("Foto: Großes Mausohr · Manuel Werner · CC BY-SA 3.0 · Wikimedia Commons", maus.foto.nachweis)
        assertEquals("Myotis.jpg", maus.foto.datei)
    }

    /** Läuft ein Signal ([amplitude] mal sin, Ausschnitt nach 0,3 s Ruhe) durch Spektrum und Rufanalyse. */
    private class Lauf(sekunden: Double, signal: (Double) -> Double) {
        val rufe = ArrayList<Ruf>()
        val erkennungen = ArrayList<Erkennung>()

        init {
            val analyse = Rufanalyse { e -> erkennungen.add(e); rufe.add(e.letzterRuf) }
            val spektrum = Spektrum { analyse.spalte(it) }
            val rauschen = DemoRufe()
            val stille = DemoRufe.Muster("Stille", 0.0, 1.0, 0.0) { 0.0 }
            val fs = Protokoll.ABTASTRATE
            val n = (sekunden * fs).toInt()
            val block = ShortArray(Protokoll.WERTE_JE_BLOCK)
            var i = 0
            while (i < n) {
                for (k in block.indices) {
                    val t = (i + k).toDouble() / fs
                    val x = rauschen.wert(t, stille) + if (t > 0.3) signal(t - 0.3) else 0.0
                    block[k] = (x.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                }
                spektrum.werte(block, block.size)
                i += block.size
            }
        }

        /** Namen der Arten, die in dieser Zeit angezeigt worden sind. */
        fun angezeigteArten(): Set<String> = erkennungen.mapNotNull { it.art?.name }.toSet()
    }

    /** Ton mit glatter Hüllkurve: [dauerS] lang, alle [abstandS] einmal (ohne Knacken an den Rändern). */
    private fun pulse(hz: Double, dauerS: Double, abstandS: Double, amplitude: Double): (Double) -> Double = { t ->
        val imPuls = t % abstandS
        if (imPuls >= dauerS) 0.0
        else {
            val huelle = sin(PI * imPuls / dauerS).let { it * it }
            amplitude * huelle * sin(2 * PI * hz * t)
        }
    }

    @Test
    fun stoertonZwischen70Und90KhzErgibtKeineArt() {
        var gefundeneRufe = 0
        for (khz in listOf(70, 75, 80, 85, 90)) {
            // Pulsfolge wie Marderschreck oder Ladegerät: 25 ms Ton alle 100 ms
            val puls = Lauf(4.0, pulse(khz * 1000.0, 0.025, 0.1, 0.2))
            gefundeneRufe += puls.rufe.size
            println("Puls $khz kHz: ${puls.rufe.size} Rufe, Arten ${puls.angezeigteArten()}")
            assertEquals("Puls $khz kHz", emptySet<String>(), puls.angezeigteArten())
            // Dauerton
            val dauer = Lauf(3.0) { t -> 0.2 * sin(2 * PI * khz * 1000.0 * t) }
            println("Dauerton $khz kHz: ${dauer.rufe.size} Rufe, Arten ${dauer.angezeigteArten()}")
            assertEquals("Dauerton $khz kHz", emptySet<String>(), dauer.angezeigteArten())
        }
        println("Pulsfolgen 70 bis 90 kHz zusammen: $gefundeneRufe Rufe, keine Art")
    }

    @Test
    fun gleichesVerfahrenFindetEineEchteArtNochImmer() {
        // Gegenprobe: Dieselbe Pulsfolge bei 45 kHz (4 ms) ist ein Ruf mit Art, der Test oben misst also etwas.
        val l = Lauf(3.0, pulse(45_000.0, 0.004, 0.1, 0.2))
        assertTrue("keine Rufe", l.rufe.isNotEmpty())
        assertNotNull(l.erkennungen.last())
    }
}
