package at.fledermaus.detektor

/** Konstanten aus doku/usb-protokoll.md. */
object Protokoll {
    const val VENDOR_ID = 0x2E8A
    const val PRODUCT_ID = 0x4642
    const val KLASSE = 0xFF
    const val UNTERKLASSE = 0x42
    const val PROTOKOLL = 0x01

    const val REQ_START = 0x01
    const val REQ_STOP = 0x02
    const val REQ_INFO = 0x03
    const val TYP_AUS = 0x41
    const val TYP_EIN = 0xC1

    const val BLOCK_BYTES = 512
    const val KOPF_BYTES = 8
    const val WERTE_JE_BLOCK = 252
    const val KENNUNG_LO: Byte = 0x7F
    const val KENNUNG_HI: Byte = 0xB4.toByte()
    const val FLAG_UEBERLAUF = 0x0001

    const val ABTASTRATE = 192_000
}

/** Inhalt der INFO-Antwort. */
data class GeraeteInfo(
    val version: Int,
    val bits: Int,
    val werteJeBlock: Int,
    val abtastrate: Int,
    val pdmTakt: Int,
) {
    companion object {
        /** null = passt zu doku/usb-protokoll.md (v1, 16 Bit, 252 Werte je Block, 192 kHz), sonst Fehlertext. */
        fun pruefen(i: GeraeteInfo): String? = when {
            i.version != 1 -> "Kästchen-Protokoll Version ${i.version} wird nicht unterstützt (erwartet: 1)"
            i.bits != 16 -> "Kästchen liefert ${i.bits} Bit statt 16 Bit"
            i.abtastrate != Protokoll.ABTASTRATE ->
                "Kästchen läuft mit ${i.abtastrate} Hz statt ${Protokoll.ABTASTRATE} Hz"
            i.werteJeBlock != Protokoll.WERTE_JE_BLOCK ->
                "Kästchen sendet ${i.werteJeBlock} Werte je Block statt ${Protokoll.WERTE_JE_BLOCK}"
            else -> null
        }

        /** Rohe INFO-Antwort ([n] Bytes gelesen) beurteilen: null = alles in Ordnung, sonst Fehlertext. */
        fun problem(antwort: ByteArray, n: Int): String? {
            val i = (if (n == 16) lesen(antwort) else null) ?: return "Gerät antwortet nicht auf INFO"
            return pruefen(i)
        }

        fun lesen(b: ByteArray): GeraeteInfo? {
            if (b.size < 16) return null
            if (b[0] != 'F'.code.toByte() || b[1] != 'L'.code.toByte() ||
                b[2] != 'D'.code.toByte() || b[3] != 'M'.code.toByte()
            ) return null
            return GeraeteInfo(
                version = b[4].toInt() and 0xFF,
                bits = b[5].toInt() and 0xFF,
                werteJeBlock = u16(b, 6),
                abtastrate = u32(b, 8),
                pdmTakt = u32(b, 12),
            )
        }
    }
}

internal fun u16(b: ByteArray, i: Int): Int =
    (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)

internal fun u32(b: ByteArray, i: Int): Int =
    u16(b, i) or (u16(b, i + 2) shl 16)
