package at.fledermaus.detektor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeitlupePegelTest {
    private val fs = 192_000

    private fun ton(amplitude: Int): ShortArray =
        ShortArray((fs * 0.6).toInt()) { (amplitude * sin(2 * PI * 45_000.0 * it / fs)).toInt().toShort() }

    private fun spitze(x: ShortArray) = x.maxOf { abs(it.toInt()) } / 32767f

    @Test
    fun zielpegelIstDreissigProzent() {
        assertEquals(0.3f, Zeitlupe.ZIELPEGEL, 0f)
        // lauter und leiser Ruf landen beide bei 30 % (bei 80 % würde das scheitern)
        for (a in intArrayOf(2_000, 20_000)) {
            val s = spitze(Zeitlupe.aufbereiten(ton(a), fs))
            assertEquals(0.3f, s, 0.01f)
        }
    }

    @Test
    fun rauschenWirdNichtUeberDenDeckelHochgezogen() {
        // 3 LSB: Faktor 200 ergibt höchstens 3/32768 · 200 ≈ 1,8 % Vollausschlag
        val s = spitze(Zeitlupe.aufbereiten(ton(3), fs))
        assertTrue(s < 0.05f)
    }
}
