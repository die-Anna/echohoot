package at.fledermaus.detektor

/**
 * Zerlegt den Bulk-Datenstrom in Blöcke (siehe doku/usb-protokoll.md).
 * Erkennt verlorene Blöcke an der Laufnummer und füllt sie mit Stille auf,
 * damit Zeitachse und Ton nicht springen.
 */
class BlockParser(private val ausgabe: (ShortArray, Int) -> Unit) {

    private val puffer = ByteArray(Protokoll.BLOCK_BYTES * 16)
    private var fuellung = 0
    private val werte = ShortArray(Protokoll.WERTE_JE_BLOCK)
    private val stille = ShortArray(Protokoll.WERTE_JE_BLOCK)
    private var letzteNummer = -1

    var bloecke = 0L; private set
    var verloren = 0L; private set
    var ueberlaeufe = 0L; private set
    var verworfeneBytes = 0L; private set

    fun zuruecksetzen() {
        fuellung = 0
        letzteNummer = -1
    }

    fun fuettern(daten: ByteArray, laenge: Int) {
        var pos = 0
        while (pos < laenge) {
            val n = minOf(laenge - pos, puffer.size - fuellung)
            System.arraycopy(daten, pos, puffer, fuellung, n)
            fuellung += n
            pos += n
            verarbeiten()
        }
    }

    private fun verarbeiten() {
        var start = 0
        while (fuellung - start >= Protokoll.BLOCK_BYTES) {
            if (puffer[start] != Protokoll.KENNUNG_LO || puffer[start + 1] != Protokoll.KENNUNG_HI) {
                start++
                verworfeneBytes++
                letzteNummer = -1
                continue
            }
            val nummer = u16(puffer, start + 2)
            val flags = u16(puffer, start + 4)
            val anzahl = u16(puffer, start + 6)
            if (anzahl > Protokoll.WERTE_JE_BLOCK) {
                start++
                verworfeneBytes++
                letzteNummer = -1
                continue
            }
            if (letzteNummer >= 0) {
                val luecke = (nummer - letzteNummer - 1) and 0xFFFF
                if (luecke in 1..LUECKE_MAX) {
                    verloren += luecke
                    repeat(luecke) { ausgabe(stille, stille.size) }
                }
            }
            letzteNummer = nummer
            if (flags and Protokoll.FLAG_UEBERLAUF != 0) ueberlaeufe++

            var p = start + Protokoll.KOPF_BYTES
            for (i in 0 until anzahl) {
                werte[i] = ((puffer[p].toInt() and 0xFF) or (puffer[p + 1].toInt() shl 8)).toShort()
                p += 2
            }
            bloecke++
            ausgabe(werte, anzahl)
            start += Protokoll.BLOCK_BYTES
        }
        if (start > 0) {
            System.arraycopy(puffer, start, puffer, 0, fuellung - start)
            fuellung -= start
        }
    }

    private companion object {
        /** Größere Lücken (z. B. nach einem Neustart des Pico) nicht auffüllen. */
        const val LUECKE_MAX = 200
    }
}
