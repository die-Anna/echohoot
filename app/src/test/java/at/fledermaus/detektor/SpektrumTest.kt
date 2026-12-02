package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SpektrumTest {

    @Test
    fun sinusLandetImRichtigenBin() {
        var letzte: FloatArray? = null
        val s = Spektrum { letzte = it.copyOf() }
        val f = 40_000.0 // HC-SR04
        val werte = ShortArray(2048) {
            (sin(2 * PI * f * it / Protokoll.ABTASTRATE) * 32767 * 0.5).toInt().toShort()
        }
        s.werte(werte, werte.size)
        val db = letzte!!
        val max = db.indices.maxBy { db[it] }
        val erwartet = (f / Spektrum.HZ_JE_BIN).toInt()
        assertTrue("Bin $max statt ~$erwartet", kotlin.math.abs(max - erwartet) <= 1)
        // halber Vollausschlag ≈ −6 dB
        assertEquals(-6f, db[max], 2f)
        // weit daneben deutlich leiser
        assertTrue(db[20] < -60f)
    }
}
