"""Pico mit Fledermaus-Firmware am PC prüfen (ohne Handy).

Liest ein paar Sekunden, zählt Blöcke, Lücken und Sprünge, misst den Durchsatz und zeigt
die lauteste Frequenz. Der HC-SR04 sendet 40 kHz nur nach einem Impuls am Trig-Pin (nach Beschreibungen
des Moduls etwa 10 µs, danach acht Schwingungen) und braucht eine eigene 5-V-Quelle (nie aus dem Pico) und
einen eigenen Auslöser (nicht Teil dieses Projekts); bleibt er stumm, ist das kein Fehler des Mikrofons.
Vor dem Stoppen fragt es den Status des Pico ab (Last, Verluste, Ring; Anfrage 0x04).
Eine ältere Firmware ohne diese Anfrage wird nur gemeldet, der Test läuft weiter.

Für den ersten Test das Gerät frisch einstecken: Beim zweiten Lauf ohne Neustecken stehen noch
bis zu 9 alte Blöcke im Sendepuffer (64er-Bau: 8), danach springt die Laufnummer um die Dauer der Pause.
Das zählt als Sprung, nicht als Verlust.

Unter Windows hebt das Skript seine eigene Priorität an (abschalten mit --normal). Der Pico puffert nur
rund 84 ms: Kommt das Skript auf einem beschäftigten PC länger nicht zum Zug, läuft die Schlange im Pico
über, und es fehlen Blöcke, obwohl am Pico alles stimmt (so gemessen am 27.11.2026, siehe
firmware/README.md, „Gemessen“).

Einmalig:  py -m pip install pyusb libusb-package numpy   (numpy nur ohne --zaehlen)
Starten:   py firmware\\tools\\pc_test.py [Sekunden] [datei.wav] [--normal]
Lange Läufe (kein Speicherbedarf, keine Frequenzanalyse, mit Abnahme-Urteil):
           py firmware\\tools\\pc_test.py 600 --zaehlen
Selbsttest der Auswertung (ohne Gerät, ohne pyusb und numpy):
           py -I -X utf8 firmware\\tools\\pc_test_selbsttest.py
"""

import struct
import sys
import time

VID, PID = 0x2E8A, 0x4642
REQ_START, REQ_STOP, REQ_INFO, REQ_STATUS = 0x01, 0x02, 0x03, 0x04
BLOCK, KOPF, KENNUNG = 512, 8, 0xB47F
FLAG_UEBERLAUF = 0x0001

# 192 000 Werte/s zu je 252 Werten im Block = rund 762 Blöcke/s
SOLL_BLOECKE_JE_S = 762
# Abnahme (Durchsatz mindestens 98 % des Solls, verloren 0, Überlauf 0 über 10 Minuten)
DURCHSATZ_MIN_PROZENT = 98.0
ABNAHME_SEKUNDEN = 600
# Sprünge der Laufnummer über dieser Zahl gelten als Pause oder Altdaten, nicht als Verlust
LUECKE_MAX = 200


# ---------------------------------------------------------------- reine Auswertung
# Alles bis zum Abschnitt „Gerät“ braucht weder USB noch numpy.

def luecke_bewerten(letzte, nummer, flags):
    """Vergleicht die Laufnummer mit der des Blocks davor.

    Liefert (verloren, sprung): verloren = ausgefallene Blöcke, sprung = Laufnummer ist um mehr
    als LUECKE_MAX weitergesprungen. Bei einem Sprung ohne Überlauf-Flag ist das eine Pause oder
    Altdaten im Sendepuffer (verloren = 0). Trägt der Block das Überlauf-Flag, hat der Pico
    selbst Daten verworfen: Dann zählt die Lücke als verloren, auch wenn sie groß ist.
    """
    if letzte is None:
        return 0, False
    luecke = (nummer - letzte - 1) & 0xFFFF
    if luecke <= LUECKE_MAX:
        return luecke, False
    if flags & FLAG_UEBERLAUF:
        return luecke, False
    return 0, True


def durchsatz(bloecke, sekunden):
    """Blöcke je Sekunde und Prozent des Solls (762 Blöcke/s)."""
    if sekunden <= 0:
        return 0.0, 0.0
    je_s = bloecke / sekunden
    return je_s, 100.0 * je_s / SOLL_BLOECKE_JE_S


class BlockZaehler:
    """Zerlegt den Bytestrom in Blöcke und zählt mit; hält auf Wunsch die Abtastwerte."""

    def __init__(self, je_block=252, sammeln=False):
        self.je_block = je_block
        self.sammeln = sammeln
        self.werte_bytes = []  # je Block die Nutzdaten (int16 LE), nur wenn sammeln
        self.puffer = bytearray()
        self.bloecke = 0
        self.werte = 0
        self.verloren = 0
        self.spruenge = 0
        self.ueberlauf = 0
        self.kaputt = 0  # Bytes, die zu keinem Block gehörten (Neusynchronisierung)
        self.letzte = None

    def fuettere(self, daten):
        self.puffer += daten
        puf, pos = self.puffer, 0
        while len(puf) - pos >= BLOCK:
            kennung, nummer, flags, n = struct.unpack_from("<HHHH", puf, pos)
            if kennung != KENNUNG or n > self.je_block:
                pos += 1
                self.kaputt += 1
                continue
            verloren, sprung = luecke_bewerten(self.letzte, nummer, flags)
            self.verloren += verloren
            self.spruenge += sprung
            self.letzte = nummer
            self.ueberlauf += flags & FLAG_UEBERLAUF
            self.bloecke += 1
            self.werte += n
            if self.sammeln:
                self.werte_bytes.append(bytes(puf[pos + KOPF:pos + KOPF + 2 * n]))
            pos += BLOCK
        del puf[:pos]


def status_auswerten(antwort):
    """Antwort auf Anfrage 0x04: 4 × uint32 LE; None bei falscher Länge."""
    antwort = bytes(antwort)
    if len(antwort) != 16:
        return None
    last, verloren, ring_verworfen, ring_knapp = struct.unpack("<4I", antwort)
    return {"last": last, "verloren": verloren,
            "ring_verworfen": ring_verworfen, "ring_knapp": ring_knapp}


def status_text(st):
    return (f"Last {st['last']} %, Schlange verloren {st['verloren']}, "
            f"Ring verworfen {st['ring_verworfen']}, Ring knapp {st['ring_knapp']}")


def status_differenz(vorher, nachher):
    """Zuwachs der Zähler seit START (die Last ist ein Momentwert und bleibt, wie sie ist)."""
    if vorher is None or nachher is None:
        return None
    d = {k: (nachher[k] - vorher[k]) & 0xFFFFFFFF
         for k in ("verloren", "ring_verworfen", "ring_knapp")}
    d["last"] = nachher["last"]
    return d


def verlust_hinweis(status_diff):
    """Ordnet Verluste nach den Zählern des Pico ein: ein Satz oder None.

    Ring verworfen über 0: Kern 1 kam mit dem Rechnen nicht nach. Nur Schlange verloren über 0:
    Der Pico hat gerechnet, aber die Blöcke wurden nicht rechtzeitig abgeholt.
    """
    if status_diff is None:
        return None
    if status_diff["ring_verworfen"] > 0:
        return ("Hinweis: Ring verworfen über 0, der Pico kam mit dem Rechnen nicht nach. "
                "Last ablesen und weiter in doku/erster-test.md, Abschnitt 6.")
    if status_diff["verloren"] > 0:
        return ("Hinweis: Schlange verloren über 0 bei Ring verworfen 0. Der Pico hat gerechnet, aber die "
                "Blöcke wurden nicht rechtzeitig abgeholt (er puffert nur rund 84 ms). Das spricht für einen "
                "beschäftigten PC, nicht für einen Fehler am Pico: andere Programme schließen, den Pico "
                "direkt am PC anstecken (ohne Hub) und den Lauf wiederholen.")
    return None


def abnahme(zaehler, sekunden, status_diff):
    """Abnahmekriterien nach usb-U8 und last-L1: Liste aus (Bedingung, erfüllt, Wert)."""
    _, prozent = durchsatz(zaehler.bloecke, sekunden)
    zeilen = [
        (f"Durchsatz mindestens {DURCHSATZ_MIN_PROZENT:.0f} % von {SOLL_BLOECKE_JE_S} Blöcken/s",
         prozent >= DURCHSATZ_MIN_PROZENT, f"{prozent:.1f} %"),
        ("verloren (Lücken in der Laufnummer) = 0", zaehler.verloren == 0, str(zaehler.verloren)),
        ("Überlauf-Flags = 0", zaehler.ueberlauf == 0, str(zaehler.ueberlauf)),
    ]
    if status_diff is not None:
        zeilen += [
            ("Schlange verloren (Pico) = 0", status_diff["verloren"] == 0,
             str(status_diff["verloren"])),
            ("Ring verworfen (Pico) = 0", status_diff["ring_verworfen"] == 0,
             str(status_diff["ring_verworfen"])),
            ("Last unter 95 % (Momentwert am Laufende, erwartet 65 bis 85 %)", status_diff["last"] < 95,
             f"{status_diff['last']} %"),
        ]
    return zeilen


def abnahme_text(zeilen, sekunden, status_da=True):
    aus = ["Abnahme:"]
    for bedingung, ok, wert in zeilen:
        aus.append(f"  {'ja  ' if ok else 'NEIN'} {bedingung}: {wert}")
    alle = all(ok for _, ok, _ in zeilen)
    if sekunden < ABNAHME_SEKUNDEN:
        aus.append(f"  Lauf nur {sekunden:.0f} s: das ist eine Vorprüfung, "
                   f"abgenommen wird erst nach {ABNAHME_SEKUNDEN // 60} Minuten.")
    if not alle:
        aus.append("  Ergebnis: NICHT bestanden")
    elif not status_da:
        aus.append("  Ergebnis: Pico-Zähler nicht geprüft (kein Status); die übrigen Bedingungen sind erfüllt")
    else:
        aus.append("  Ergebnis: alle Bedingungen erfüllt")
    return "\n".join(aus)


def fortschritt_text(zaehler, sekunden):
    je_s, prozent = durchsatz(zaehler.bloecke, sekunden)
    return (f"{sekunden:6.0f} s: {zaehler.bloecke} Blöcke ({je_s:.0f}/s, {prozent:.1f} % des Solls), "
            f"verloren {zaehler.verloren}, Sprünge {zaehler.spruenge}, "
            f"Überlauf-Flags {zaehler.ueberlauf}")


# ---------------------------------------------------------------- Gerät

def prioritaet_anheben():
    """Windows: setzt den eigenen Prozess auf hohe Priorität. Liefert True, wenn es geklappt hat.

    Braucht keine Administratorrechte. Auf anderen Systemen geschieht nichts (False).
    """
    if sys.platform != "win32":
        return False
    try:
        import ctypes
        k32 = ctypes.WinDLL("kernel32")
        k32.GetCurrentProcess.restype = ctypes.c_void_p
        k32.GetCurrentThread.restype = ctypes.c_void_p
        k32.SetPriorityClass.argtypes = [ctypes.c_void_p, ctypes.c_uint32]
        k32.SetThreadPriority.argtypes = [ctypes.c_void_p, ctypes.c_int]
        ok = k32.SetPriorityClass(k32.GetCurrentProcess(), 0x00000080)  # HIGH_PRIORITY_CLASS
        k32.SetThreadPriority(k32.GetCurrentThread(), 2)                # THREAD_PRIORITY_HIGHEST
        return bool(ok)
    except (OSError, AttributeError):
        return False


def status_abfragen(dev, itf, usb_fehler):
    """Fragt den Status ab. None, wenn die Firmware die Anfrage nicht kennt (Stall) oder nicht antwortet."""
    try:
        antwort = dev.ctrl_transfer(0xC1, REQ_STATUS, 0, itf, 16, timeout=500)
    except usb_fehler:
        return None
    return status_auswerten(antwort)


def main(argv) -> int:
    schalter = [a for a in argv[1:] if a.startswith("--")]
    ort = [a for a in argv[1:] if not a.startswith("--")]
    zaehlen = "--zaehlen" in schalter
    normal = "--normal" in schalter
    unbekannt = [s for s in schalter if s not in ("--zaehlen", "--normal")]
    if unbekannt:
        print("Unbekannter Schalter:", " ".join(unbekannt), "(es gibt --zaehlen und --normal)")
        return 2
    sekunden = float(ort[0]) if len(ort) > 0 else 3.0
    wav_datei = ort[1] if len(ort) > 1 else None
    if zaehlen and wav_datei:
        print("Mit --zaehlen werden keine Abtastwerte gehalten, also auch keine WAV-Datei geschrieben.")
        return 2
    if not zaehlen and sekunden > 60:
        print(f"Hinweis: {sekunden:.0f} s im Speicher sind viel (rund 0,4 MB je Sekunde, dazu die "
              "Frequenzanalyse). Für lange Läufe --zaehlen verwenden.")
    if not normal and prioritaet_anheben():
        print("Priorität des Testprogramms angehoben (abschalten mit --normal).")

    import libusb_package
    import usb.core
    import usb.util

    backend = libusb_package.get_libusb1_backend()
    dev = usb.core.find(idVendor=VID, idProduct=PID, backend=backend)
    if dev is None:
        print("Pico nicht gefunden. Läuft die Fledermaus-Firmware? (LED blinkt langsam)")
        return 1
    print(f"Gefunden: {usb.util.get_string(dev, dev.iProduct)}, "
          f"Seriennummer {usb.util.get_string(dev, dev.iSerialNumber)}")
    dev.set_configuration()
    itf = 0

    info = bytes(dev.ctrl_transfer(0xC1, REQ_INFO, 0, itf, 16, timeout=500))
    magie, version, bits, je_block, rate, takt = struct.unpack("<4sBBHII", info)
    if magie != b"FLDM":
        print("Unerwartete INFO-Antwort:", info.hex())
        return 1
    print(f"Protokoll v{version}, {bits} Bit, {rate} Hz, PDM-Takt {takt / 1e6:.3f} MHz")

    # Die Zähler im Pico laufen seit dem Einschalten; für den Lauf zählt der Zuwachs.
    status_vorher = status_abfragen(dev, itf, usb.core.USBError)

    zaehler = BlockZaehler(je_block, sammeln=not zaehlen)
    zeitueberschreitungen = 0
    status_nachher = None
    dev.ctrl_transfer(0x41, REQ_START, 0, itf, None, timeout=500)
    t0 = time.monotonic()
    naechste_meldung = 30.0
    gemessen = 0.0
    try:
        while time.monotonic() - t0 < sekunden:
            try:
                zaehler.fuettere(dev.read(0x81, 16384, timeout=500))
            except usb.core.USBTimeoutError:
                zeitueberschreitungen += 1
                if zeitueberschreitungen <= 5:
                    print("Zeitüberschreitung beim Lesen")
            except usb.core.USBError as e:
                # Gerät abgesteckt (Kontaktwackler, Kabel): bis hierher auswerten
                print(f"Gerät weg nach {time.monotonic() - t0:.1f} s ({e}), "
                      "ausgewertet wird, was bis jetzt kam.")
                break
            if zaehlen and time.monotonic() - t0 >= naechste_meldung:
                print(fortschritt_text(zaehler, time.monotonic() - t0))
                naechste_meldung += 30.0
    except KeyboardInterrupt:
        print("Abgebrochen, ausgewertet wird, was bis jetzt kam.")
    finally:
        gemessen = time.monotonic() - t0
        status_nachher = status_abfragen(dev, itf, usb.core.USBError)  # vor STOP und vor dem Freigeben
        try:
            dev.ctrl_transfer(0x41, REQ_STOP, 0, itf, None, timeout=500)
        except usb.core.USBError:
            pass  # Gerät weg oder antwortet nicht: die Auswertung läuft trotzdem
        finally:
            usb.util.dispose_resources(dev)

    if zeitueberschreitungen > 5:
        print(f"Zeitüberschreitungen beim Lesen insgesamt: {zeitueberschreitungen}")

    if zaehler.bloecke == 0:
        print("Keine gültigen Blöcke empfangen.")
        return 1
    erhalten = zaehler.werte / rate
    je_s, prozent = durchsatz(zaehler.bloecke, gemessen)
    print(f"{zaehler.bloecke} Blöcke, {zaehler.werte} Werte = {erhalten:.2f} s in {gemessen:.2f} s; "
          f"verloren {zaehler.verloren}, Überlauf-Flags {zaehler.ueberlauf}, "
          f"Müll-Bytes {zaehler.kaputt}")
    print(f"Durchsatz: {je_s:.1f} Blöcke/s = {prozent:.1f} % des Solls von {SOLL_BLOECKE_JE_S} "
          f"(Soll mindestens {DURCHSATZ_MIN_PROZENT:.0f} %)")
    print(f"Sprünge der Laufnummer über {LUECKE_MAX}: {zaehler.spruenge} "
          "(Pause oder Altdaten, keine Verluste)")

    if status_nachher is None:
        print("Status (Anfrage 0x04): von dieser Firmware nicht unterstützt oder keine Antwort.")
    else:
        print("Status des Pico (Zähler seit dem Einschalten): " + status_text(status_nachher))
        diff = status_differenz(status_vorher, status_nachher)
        if diff is not None:
            print(f"Zuwachs seit START: Schlange verloren {diff['verloren']}, "
                  f"Ring verworfen {diff['ring_verworfen']}, Ring knapp {diff['ring_knapp']}")
    diff = status_differenz(status_vorher, status_nachher)
    hinweis = verlust_hinweis(diff)
    if zaehlen:
        zeilen = abnahme(zaehler, gemessen, diff)
        print(abnahme_text(zeilen, gemessen, status_da=diff is not None))
        if hinweis:
            print(hinweis)
        return 0 if all(ok for _, ok, _ in zeilen) else 1
    if hinweis:
        print(hinweis)

    import numpy as np
    import wave

    nutzdaten = np.frombuffer(b"".join(zaehler.werte_bytes), "<i2")
    x = nutzdaten.astype(np.float64) / 32768
    pegel = 20 * np.log10(np.sqrt(np.mean(x**2)) + 1e-12)
    spitze = 20 * np.log10(np.max(np.abs(x)) + 1e-12)
    print(f"Pegel {pegel:.1f} dBFS (RMS), Spitze {spitze:.1f} dBFS")

    # lauteste Frequenz über 15 kHz (darunter Raumgeräusche)
    n = 1 << int(np.log2(min(len(x), 1 << 18)))
    spek = np.abs(np.fft.rfft(x[:n] * np.hanning(n)))
    f = np.fft.rfftfreq(n, 1 / rate)
    ab = f > 15000
    i = np.argmax(spek[ab])
    f_max = f[ab][i]
    rel = 20 * np.log10(spek[ab][i] / (np.median(spek[ab]) + 1e-12))
    print(f"Lauteste Frequenz über 15 kHz: {f_max / 1000:.2f} kHz ({rel:.0f} dB über dem Median)")

    if wav_datei:
        with wave.open(wav_datei, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(rate)
            w.writeframes(nutzdaten.astype("<i2").tobytes())
        print(f"Aufnahme gespeichert: {wav_datei} ({rate} Hz, z. B. in Audacity ansehen)")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
