package at.fledermaus.detektor

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Einfache WAV-Dateien: 16 Bit, mono. */
object Wav {

    fun schreiben(datei: File, pcm: ShortArray, rate: Int) {
        val daten = pcm.size * 2
        val b = ByteBuffer.allocate(44 + daten).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + daten).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16)
            .putShort(1)            // PCM
            .putShort(1)            // mono
            .putInt(rate)
            .putInt(rate * 2)       // Bytes je Sekunde
            .putShort(2)            // Bytes je Abtastwert
            .putShort(16)
        b.put("data".toByteArray()).putInt(daten)
        for (s in pcm) b.putShort(s)
        datei.parentFile?.mkdirs()
        val temp = File(datei.path + ".teil")
        temp.writeBytes(b.array())
        // erst fertig schreiben, dann umbenennen: das Log sieht nie eine halbe Datei
        if (!temp.renameTo(datei)) {
            datei.delete()
            check(temp.renameTo(datei)) { "Umbenennen fehlgeschlagen: $datei" }
        }
    }

    /** Liefert Abtastwerte und Abtastrate; wirft bei kaputten Dateien. */
    fun lesen(datei: File): Pair<ShortArray, Int> {
        val b = ByteBuffer.wrap(datei.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        require(b.remaining() >= 12 && kennung(b, 0) == "RIFF" && kennung(b, 8) == "WAVE") { "keine WAV-Datei" }
        var pos = 12
        var rate = 0
        while (pos + 8 <= b.limit()) {
            val name = kennung(b, pos)
            val laenge = b.getInt(pos + 4)
            val inhalt = pos + 8
            when (name) {
                "fmt " -> {
                    require(b.getShort(inhalt).toInt() == 1 && b.getShort(inhalt + 2).toInt() == 1 &&
                        b.getShort(inhalt + 14).toInt() == 16) { "nur 16 Bit mono" }
                    rate = b.getInt(inhalt + 4)
                }
                "data" -> {
                    require(rate > 0) { "fmt fehlt" }
                    val n = minOf(laenge, b.limit() - inhalt) / 2
                    return ShortArray(n) { b.getShort(inhalt + 2 * it) } to rate
                }
            }
            pos = inhalt + laenge + (laenge and 1)
        }
        error("data fehlt")
    }

    private fun kennung(b: ByteBuffer, pos: Int) = String(ByteArray(4) { b.get(pos + it) }, Charsets.US_ASCII)
}
