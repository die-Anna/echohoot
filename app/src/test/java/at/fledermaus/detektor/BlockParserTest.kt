package at.fledermaus.detektor

import org.junit.Assert.assertEquals
import org.junit.Test

class BlockParserTest {

    private fun block(nummer: Int, start: Int, flags: Int = 0): ByteArray {
        val b = ByteArray(Protokoll.BLOCK_BYTES)
        b[0] = Protokoll.KENNUNG_LO
        b[1] = Protokoll.KENNUNG_HI
        b[2] = (nummer and 0xFF).toByte(); b[3] = (nummer shr 8).toByte()
        b[4] = flags.toByte(); b[5] = 0
        b[6] = Protokoll.WERTE_JE_BLOCK.toByte(); b[7] = 0
        for (i in 0 until Protokoll.WERTE_JE_BLOCK) {
            val v = (start + i - 126).toShort().toInt()
            b[8 + 2 * i] = (v and 0xFF).toByte()
            b[9 + 2 * i] = (v shr 8).toByte()
        }
        return b
    }

    private class Sammler {
        val werte = ArrayList<Short>()
        val f: (ShortArray, Int) -> Unit = { d, n -> for (i in 0 until n) werte.add(d[i]) }
    }

    @Test
    fun liestBloeckeAuchStueckweise() {
        val s = Sammler()
        val p = BlockParser(s.f)
        val daten = block(0, 0) + block(1, 1000)
        // in krummen Stücken wie bei USB
        var pos = 0
        while (pos < daten.size) {
            val n = minOf(37, daten.size - pos)
            p.fuettern(daten.copyOfRange(pos, pos + n), n)
            pos += n
        }
        assertEquals(504, s.werte.size)
        assertEquals((-126).toShort(), s.werte[0])
        assertEquals((1000 - 126).toShort(), s.werte[252])
        assertEquals(2L, p.bloecke)
        assertEquals(0L, p.verloren)
    }

    @Test
    fun fuelltLueckenMitStille() {
        val s = Sammler()
        val p = BlockParser(s.f)
        val daten = block(65534, 0) + block(1, 0) // 65535 und 0 fehlen
        p.fuettern(daten, daten.size)
        assertEquals(2L, p.verloren)
        assertEquals(4 * 252, s.werte.size)
        assertEquals(0.toShort(), s.werte[252])
    }

    @Test
    fun findetNachMuellWiederAnfang() {
        val s = Sammler()
        val p = BlockParser(s.f)
        val daten = byteArrayOf(1, 2, 3, 0x7F) + block(5, 0, flags = 1)
        p.fuettern(daten, daten.size)
        assertEquals(1L, p.bloecke)
        assertEquals(4L, p.verworfeneBytes)
        assertEquals(1L, p.ueberlaeufe)
    }

    @Test
    fun infoLesen() {
        val b = byteArrayOf(
            'F'.code.toByte(), 'L'.code.toByte(), 'D'.code.toByte(), 'M'.code.toByte(),
            1, 16, 252.toByte(), 0,
            0x00, 0xEE.toByte(), 0x02, 0x00, // 192000
            0x00, 0xE0.toByte(), 0x2E, 0x00, // 3072000
        )
        val i = GeraeteInfo.lesen(b)!!
        assertEquals(192_000, i.abtastrate)
        assertEquals(3_072_000, i.pdmTakt)
        assertEquals(252, i.werteJeBlock)
    }
}
