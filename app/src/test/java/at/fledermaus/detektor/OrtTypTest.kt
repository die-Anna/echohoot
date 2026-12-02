package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Diensttyp „location“ mit Rückfall (Entscheidung 18): Wunsch und Fangnetz, ohne Android. */
class OrtTypTest {

    @Test
    fun typOrtNurMitAllenVoraussetzungenUndAbAndroid10() {
        assertTrue(HoerDienst.ortTypGewuenscht(29, ortAn = true, erlaubt = true, ortsdienstAn = true))
        assertTrue(HoerDienst.ortTypGewuenscht(35, ortAn = true, erlaubt = true, ortsdienstAn = true))
        assertFalse(HoerDienst.ortTypGewuenscht(28, ortAn = true, erlaubt = true, ortsdienstAn = true))
        assertFalse(HoerDienst.ortTypGewuenscht(26, ortAn = true, erlaubt = true, ortsdienstAn = true))
        assertFalse(HoerDienst.ortTypGewuenscht(34, ortAn = false, erlaubt = true, ortsdienstAn = true))
        assertFalse(HoerDienst.ortTypGewuenscht(34, ortAn = true, erlaubt = false, ortsdienstAn = true))
        assertFalse(HoerDienst.ortTypGewuenscht(34, ortAn = true, erlaubt = true, ortsdienstAn = false))
    }

    @Test
    fun ohneWunschEinVersuchNurMitGeraet() {
        val versuche = ArrayList<Boolean>()
        val e = Vordergrund.versuchen(false) { versuche.add(it) }
        assertEquals(Vordergrund.Ergebnis.NUR_GERAET, e)
        assertEquals(listOf(false), versuche)
    }

    @Test
    fun mitWunschKlapptDerErsteVersuch() {
        val versuche = ArrayList<Boolean>()
        val e = Vordergrund.versuchen(true) { versuche.add(it) }
        assertEquals(Vordergrund.Ergebnis.MIT_ORT, e)
        assertEquals(listOf(true), versuche)
    }

    @Test
    fun wirftDerOrtTypGehtEsNurMitGeraet() {
        val versuche = ArrayList<Boolean>()
        val e = Vordergrund.versuchen(true) {
            versuche.add(it)
            if (it) throw SecurityException("Typ location nicht erlaubt")
        }
        assertEquals(Vordergrund.Ergebnis.NUR_GERAET, e)
        assertEquals(listOf(true, false), versuche)
    }

    @Test
    fun scheitertAuchDerRueckfallGibtEsGescheitertUndKeineAusnahme() {
        val e = Vordergrund.versuchen(true) { throw IllegalStateException("nicht erlaubt") }
        assertEquals(Vordergrund.Ergebnis.GESCHEITERT, e)
        val e2 = Vordergrund.versuchen(false) { throw SecurityException() }
        assertEquals(Vordergrund.Ergebnis.GESCHEITERT, e2)
    }
}
