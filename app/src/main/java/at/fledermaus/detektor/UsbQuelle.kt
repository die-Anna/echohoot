package at.fledermaus.detektor

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager

/** Liest den Pico über die USB-Host-API (Protokoll in doku/usb-protokoll.md). */
class UsbQuelle(private val manager: UsbManager, val geraet: UsbDevice) : Quelle {
    override val name = "Kästchen"
    @Volatile private var laeuft = false
    /** Ob die Quelle erfolgreich gestartet ist und liest */
    val aktiv get() = laeuft
    private var thread: Thread? = null
    private var verbindung: UsbDeviceConnection? = null
    private var schnittstelle: UsbInterface? = null
    private var parser: BlockParser? = null
    var info: GeraeteInfo? = null; private set

    override fun zustand(): String {
        val p = parser ?: return "Kästchen nicht verbunden"
        val i = info
        val rate = if (i != null) "${i.abtastrate / 1000}\u00A0kHz" else "?"
        return "Kästchen $rate · Blöcke ${p.bloecke} · verloren ${p.verloren} · Überlauf ${p.ueberlaeufe}"
    }

    override fun starten(empfaenger: (ShortArray, Int) -> Unit, fehler: (String?) -> Unit) {
        if (laeuft) return
        val iface = finden(geraet) ?: return fehler("Keine Fledermaus-Schnittstelle am Gerät")
        val ep = (0 until iface.endpointCount).map { iface.getEndpoint(it) }.firstOrNull {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN
        } ?: return fehler("Kein Bulk-Endpunkt")
        val v = manager.openDevice(geraet) ?: return fehler("USB-Gerät lässt sich nicht öffnen")
        if (!v.claimInterface(iface, true)) {
            v.close()
            return fehler("Schnittstelle belegt")
        }
        val antwort = ByteArray(16)
        val n = v.controlTransfer(Protokoll.TYP_EIN, Protokoll.REQ_INFO, 0, iface.id, antwort, 16, 500)
        info = if (n == 16) GeraeteInfo.lesen(antwort) else null
        val problem = GeraeteInfo.problem(antwort, n)
        if (problem != null) {
            v.releaseInterface(iface); v.close()
            return fehler(problem)
        }
        verbindung = v
        schnittstelle = iface
        val p = BlockParser(empfaenger).also { parser = it }
        var s = v.controlTransfer(Protokoll.TYP_AUS, Protokoll.REQ_START, 0, iface.id, null, 0, 500)
        if (s < 0) {
            // einmal nach kurzer Pause noch einmal versuchen
            try { Thread.sleep(50) } catch (_: InterruptedException) { }
            s = v.controlTransfer(Protokoll.TYP_AUS, Protokoll.REQ_START, 0, iface.id, null, 0, 500)
        }
        if (s < 0) {
            v.releaseInterface(iface); v.close()
            verbindung = null
            schnittstelle = null
            parser = null
            return fehler("Das Kästchen startet nicht. Bitte abstecken und wieder anstecken.")
        }
        laeuft = true
        thread = Thread({ lesen(v, ep, p, fehler) }, "usb").also { it.start() }
    }

    private fun lesen(v: UsbDeviceConnection, ep: UsbEndpoint, p: BlockParser, fehler: (String?) -> Unit) {
        // Höhere Priorität, damit die Verarbeitung die Schlange im Kästchen (nur rund 84 ms) nicht überlaufen lässt
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        } catch (_: Exception) {
        }
        // 4 KiB = 8 Blöcke: kleine Häppchen, damit Ton und Bild nicht in Schüben kommen
        val puffer = ByteArray(PUFFER_BYTES)
        var letzteDaten = System.nanoTime()
        var letzterStart = letzteDaten   // der START aus starten()
        var gemeldet = false
        while (laeuft) {
            val n = v.bulkTransfer(ep, puffer, puffer.size, 250)
            if (n > 0) {
                letzteDaten = System.nanoTime()
                if (gemeldet) {
                    gemeldet = false
                    fehler(null)   // es kommen wieder Daten: Meldung zurücknehmen
                }
                try {
                    p.fuettern(puffer, n)
                } catch (e: Exception) {
                    fehler("Fehler bei der Verarbeitung: ${e.message ?: e.javaClass.simpleName}")
                }
            } else {
                // n < 0: Zeitüberschreitung oder Fehler (z. B. abgesteckt); nicht im Leerlauf drehen
                if (n < 0) {
                    try { Thread.sleep(20) } catch (_: InterruptedException) { return }
                }
                val jetzt = System.nanoTime()
                if (!gemeldet && jetzt - letzteDaten > KEINE_DATEN_NS) {
                    gemeldet = true
                    fehler("Keine Daten vom Kästchen")
                }
                // Der Strom steht (z. B. nach einem Wackler am Kabel): START wiederholen, auch nach der Meldung.
                // Kurzes Timeout, weil dieser Thread dabei nicht liest.
                if (startWiederholen(jetzt, letzteDaten, letzterStart)) {
                    schnittstelle?.let {
                        v.controlTransfer(Protokoll.TYP_AUS, Protokoll.REQ_START, 0, it.id, null, 0, START_TIMEOUT_MS)
                    }
                    letzterStart = System.nanoTime()
                }
            }
        }
    }

    override fun stoppen() {
        laeuft = false
        thread?.join(1000)
        thread = null
        val v = verbindung ?: return
        val iface = schnittstelle
        if (iface != null) {
            v.controlTransfer(Protokoll.TYP_AUS, Protokoll.REQ_STOP, 0, iface.id, null, 0, 200)
            v.releaseInterface(iface)
        }
        v.close()
        verbindung = null
    }

    companion object {
        const val PUFFER_BYTES = 8 * Protokoll.BLOCK_BYTES
        private const val KEINE_DATEN_NS = 2_000_000_000L
        private const val START_TIMEOUT_MS = 200

        /**
         * Ob START wiederholt werden soll: erst wenn seit mehr als 2 s nichts kam und der letzte START ebenso lange
         * her ist (START verwirft die Schlange im Kästchen, darum nie bei fließenden Daten). Zeiten in Nanosekunden.
         */
        internal fun startWiederholen(jetzt: Long, letzteDaten: Long, letzterStart: Long): Boolean =
            jetzt - letzteDaten > KEINE_DATEN_NS && jetzt - letzterStart > KEINE_DATEN_NS

        fun finden(geraet: UsbDevice): UsbInterface? =
            (0 until geraet.interfaceCount).map { geraet.getInterface(it) }.firstOrNull {
                it.interfaceClass == Protokoll.KLASSE &&
                    it.interfaceSubclass == Protokoll.UNTERKLASSE &&
                    it.interfaceProtocol == Protokoll.PROTOKOLL
            }
    }
}
