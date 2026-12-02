r"""Selbsttest der Auswertung in pc_test.py mit künstlichen Blöcken.

Braucht weder ein Gerät noch pyusb oder numpy:
    py -I -X utf8 firmware\tools\pc_test_selbsttest.py
"""

import os
import struct
import sys
import unittest

# Mit „py -I“ ist der Ordner des Skripts nicht automatisch im Suchpfad.
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import pc_test as p  # noqa: E402


def block(nummer, flags=0, n=252, wert=100):
    kopf = struct.pack("<HHHH", p.KENNUNG, nummer & 0xFFFF, flags, n)
    daten = struct.pack("<h", wert) * n
    return (kopf + daten).ljust(p.BLOCK, b"\0")


def strom(nummern, **kw):
    return b"".join(block(n, **kw) for n in nummern)


class Auswertung(unittest.TestCase):
    def test_lueckenlos(self):
        z = p.BlockZaehler()
        z.fuettere(strom(range(10, 60)))
        self.assertEqual((z.bloecke, z.verloren, z.spruenge, z.ueberlauf, z.kaputt),
                         (50, 0, 0, 0, 0))
        self.assertEqual(z.werte, 50 * 252)

    def test_luecke_zaehlt_als_verloren(self):
        z = p.BlockZaehler()
        z.fuettere(strom([1, 2, 3, 8, 9]))  # 4 bis 7 fehlen
        self.assertEqual((z.bloecke, z.verloren, z.spruenge), (5, 4, 0))

    def test_luecke_genau_an_der_grenze(self):
        z = p.BlockZaehler()
        z.fuettere(strom([0, p.LUECKE_MAX + 1]))  # 200 fehlende Blöcke: noch ein Verlust
        self.assertEqual((z.verloren, z.spruenge), (p.LUECKE_MAX, 0))
        z = p.BlockZaehler()
        z.fuettere(strom([0, p.LUECKE_MAX + 2]))  # 201: Sprung
        self.assertEqual((z.verloren, z.spruenge), (0, 1))

    def test_sprung_nach_pause_ist_kein_verlust(self):
        # 8 Altblöcke aus dem Sendepuffer, dann nach 10 s Pause etwa 7620 Blöcke weiter
        z = p.BlockZaehler()
        z.fuettere(strom(range(100, 108)))
        z.fuettere(strom(range(100 + 8 + 7620, 100 + 8 + 7620 + 20)))
        self.assertEqual((z.bloecke, z.verloren, z.spruenge), (28, 0, 1))

    def test_grosser_sprung_mit_ueberlauf_flag_ist_verlust(self):
        z = p.BlockZaehler()
        z.fuettere(block(10) + block(10 + 1 + 300, flags=p.FLAG_UEBERLAUF))
        self.assertEqual((z.verloren, z.spruenge, z.ueberlauf), (300, 0, 1))

    def test_ueberlauf_flag_wird_gezaehlt(self):
        z = p.BlockZaehler()
        z.fuettere(block(1) + block(2, flags=1) + block(3) + block(4, flags=1))
        self.assertEqual((z.ueberlauf, z.verloren, z.spruenge), (2, 0, 0))

    def test_laufnummer_laeuft_ueber(self):
        z = p.BlockZaehler()
        z.fuettere(strom([65534, 65535, 0, 1]))
        self.assertEqual((z.bloecke, z.verloren, z.spruenge), (4, 0, 0))
        z = p.BlockZaehler()
        z.fuettere(strom([65535, 2]))  # 0 und 1 fehlen
        self.assertEqual(z.verloren, 2)

    def test_doppelte_nummer_ist_sprung(self):
        z = p.BlockZaehler()
        z.fuettere(strom([5, 5]))
        self.assertEqual((z.verloren, z.spruenge), (0, 1))

    def test_stueckweise_gefuettert(self):
        ganz = strom(range(20))
        z = p.BlockZaehler()
        for i in range(0, len(ganz), 100):  # Lesestücke ohne Rücksicht auf Blockgrenzen
            z.fuettere(ganz[i:i + 100])
        self.assertEqual((z.bloecke, z.verloren, z.kaputt), (20, 0, 0))

    def test_muell_vor_dem_block_wird_uebersprungen(self):
        z = p.BlockZaehler()
        z.fuettere(b"\x01\x02\x03" + strom([7, 8, 9]))
        self.assertEqual((z.bloecke, z.kaputt, z.verloren), (3, 3, 0))

    def test_zu_viele_werte_ist_kein_block(self):
        z = p.BlockZaehler(je_block=252)
        z.fuettere(block(1, n=253) + strom([2, 3]))
        self.assertEqual(z.bloecke, 2)
        self.assertGreater(z.kaputt, 0)

    def test_zaehlmodus_haelt_keine_werte(self):
        z = p.BlockZaehler(sammeln=False)
        z.fuettere(strom(range(30)))
        self.assertEqual(z.werte_bytes, [])
        self.assertEqual(z.werte, 30 * 252)

    def test_sammelmodus_haelt_die_werte(self):
        z = p.BlockZaehler(sammeln=True)
        z.fuettere(strom(range(3), wert=-2))
        self.assertEqual(len(z.werte_bytes), 3)
        self.assertEqual(z.werte_bytes[0], struct.pack("<h", -2) * 252)


class Durchsatz(unittest.TestCase):
    def test_soll(self):
        je_s, prozent = p.durchsatz(7620, 10.0)
        self.assertAlmostEqual(je_s, 762.0)
        self.assertAlmostEqual(prozent, 100.0)

    def test_zu_wenig(self):
        _, prozent = p.durchsatz(6000, 10.0)
        self.assertAlmostEqual(prozent, 78.74, places=2)
        self.assertLess(prozent, p.DURCHSATZ_MIN_PROZENT)

    def test_null_sekunden(self):
        self.assertEqual(p.durchsatz(10, 0), (0.0, 0.0))


class StatusUndAbnahme(unittest.TestCase):
    def test_status_auswerten(self):
        st = p.status_auswerten(struct.pack("<4I", 72, 1, 2, 3))
        self.assertEqual(st, {"last": 72, "verloren": 1, "ring_verworfen": 2, "ring_knapp": 3})
        self.assertIn("Last 72 %", p.status_text(st))

    def test_status_falsche_laenge(self):
        self.assertIsNone(p.status_auswerten(b"\0" * 8))
        self.assertIsNone(p.status_auswerten(b""))

    def test_differenz(self):
        v = {"last": 10, "verloren": 5, "ring_verworfen": 7, "ring_knapp": 1}
        n = {"last": 80, "verloren": 5, "ring_verworfen": 7, "ring_knapp": 4}
        d = p.status_differenz(v, n)
        self.assertEqual((d["last"], d["verloren"], d["ring_verworfen"], d["ring_knapp"]),
                         (80, 0, 0, 3))
        self.assertIsNone(p.status_differenz(None, n))
        self.assertIsNone(p.status_differenz(v, None))

    def test_hinweis_schlange_voll(self):
        # so am 27.11.2026 gemessen: der PC holte nicht rechtzeitig ab, der Ring blieb sauber
        d = {"last": 83, "verloren": 394, "ring_verworfen": 0, "ring_knapp": 0}
        text = p.verlust_hinweis(d)
        self.assertIn("nicht rechtzeitig abgeholt", text)
        self.assertIn("beschäftigten PC", text)

    def test_hinweis_ring_geht_vor(self):
        d = {"last": 97, "verloren": 5, "ring_verworfen": 2, "ring_knapp": 9}
        text = p.verlust_hinweis(d)
        self.assertIn("Ring verworfen", text)
        self.assertNotIn("beschäftigten PC", text)

    def test_kein_hinweis_ohne_verlust(self):
        d = {"last": 83, "verloren": 0, "ring_verworfen": 0, "ring_knapp": 3}
        self.assertIsNone(p.verlust_hinweis(d))
        self.assertIsNone(p.verlust_hinweis(None))

    def test_abnahme_bestanden(self):
        z = p.BlockZaehler()
        z.bloecke = 7620
        d = {"last": 75, "verloren": 0, "ring_verworfen": 0, "ring_knapp": 0}
        zeilen = p.abnahme(z, 10.0, d)
        self.assertTrue(all(ok for _, ok, _ in zeilen))
        self.assertIn("alle Bedingungen erfüllt", p.abnahme_text(zeilen, 10.0))
        self.assertIn("Vorprüfung", p.abnahme_text(zeilen, 10.0))
        self.assertNotIn("Vorprüfung", p.abnahme_text(zeilen, 600.0))

    def test_abnahme_faellt_durch(self):
        z = p.BlockZaehler()
        z.bloecke = 7620
        z.verloren = 3
        d = {"last": 97, "verloren": 0, "ring_verworfen": 1, "ring_knapp": 0}
        zeilen = p.abnahme(z, 10.0, d)
        fehler = [b for b, ok, _ in zeilen if not ok]
        self.assertEqual(len(fehler), 3)  # verloren, Ring verworfen, Last
        self.assertIn("NICHT bestanden", p.abnahme_text(zeilen, 600.0))

    def test_abnahme_ohne_status(self):
        z = p.BlockZaehler()
        z.bloecke = 7620
        zeilen = p.abnahme(z, 10.0, None)
        self.assertEqual(len(zeilen), 3)
        self.assertTrue(all(ok for _, ok, _ in zeilen))
        text = p.abnahme_text(zeilen, 600.0, status_da=False)
        self.assertIn("nicht geprüft", text)
        self.assertNotIn("alle Bedingungen erfüllt", text)

    def test_abnahme_zu_wenig_durchsatz(self):
        z = p.BlockZaehler()
        z.bloecke = 6000  # 600 Blöcke/s statt 762
        d = {"last": 75, "verloren": 0, "ring_verworfen": 0, "ring_knapp": 0}
        zeilen = p.abnahme(z, 10.0, d)
        self.assertFalse(zeilen[0][1])
        self.assertTrue(all(ok for _, ok, _ in zeilen[1:]))
        self.assertIn("NICHT bestanden", p.abnahme_text(zeilen, 600.0))


if __name__ == "__main__":
    unittest.main(verbosity=2)
