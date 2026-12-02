// Zweistufige Dezimierung, alles in float (der M33 im RP2350 hat eine FPU).
//
// Stufe 1: FIR direkt auf den Bits, 3,072 MHz -> 384 kHz (÷8).
//   192 Abgriffe = 24 Bytes; je Byte ein vorberechneter Tabellenwert.
//   Grenze 130 kHz; Sperrbereich ab ~175 kHz, nötig wäre erst ab 288 kHz.
// Stufe 2: FIR, 384 kHz -> 192 kHz (÷2), 96 Abgriffe, Grenze 96 kHz.
//   Durchlass bis ~85 kHz, Sperrbereich ab ~107 kHz.
//   Rückfaltung: Töne zwischen 96 und 106 kHz klappen an der Nyquist-Frequenz der
//   Ausgangsrate (96 kHz) ins Nutzband und werden nur schwach gedämpft (laut Gegenprüfer
//   gerechnet: 98 kHz -10,5 dB, 100 kHz -17 dB, 106 kHz -59 dB, ab 108 kHz unter -78 dB).
//   Das Nutzband endet praktisch bei ~90 kHz. Bauartbedingt, gilt für jede Fassung dieser
//   Stufe (Durchsicht 2, filter-N1).
//   Wahlweise (Übersetzungsschalter FM_HALBBAND=1, Vorgabe 0 = Filter wie oben):
//   97 Abgriffe als Halbband. Die Grenze 96 kHz ist ein Viertel der Abtastrate 384 kHz,
//   deshalb ist jeder zweite Koeffizient null (außer der Mitte); gerechnet werden nur
//   die Mitte und 24 Paare. Gerechnet (nicht gemessen) laut Durchsicht 2, filter-F1:
//   Frequenzgang praktisch gleich: im Übergang 105 bis 107 kHz bis etwa 1,4 dB besser,
//   darüber gleich (rund -75 dB), Durchlass bei 90 kHz -0,45 dB (Stufe 2 allein, gerechnet). Befehle der
//   Stufe 2 je Ausgabewert (Schleife einzeln mit arm-none-eabi-gcc -O2 übersetzt und gezählt,
//   ohne Rahmen): 248 heute, 128 als Halbband; davon Ladebefehle 145 gegen 75. Umschalten erst, wenn die am Gerät gemessene
//   Last über 85 % liegt (README, Abschnitt Filter).
// Danach Gleichanteil-Sperre und Verstärkung.
//
// Rechenzeit (Budget auf Kern 1: ~400 Takte je PDM-Byte, alle 2,6 µs bei 153,6 MHz):
//   - die Filterschleifen (stueck, dsp_verarbeiten) laufen aus dem RAM; memcpy und memmove
//     liegen als Bibliotheksfunktionen im Flash (Cache), das sind etwa 1 % Last
//     (Durchsicht 2, last-L2, gerechnet, nicht gemessen),
//   - beide Stufen arbeiten auf einem linearen Verlauf, der am Anfang jedes Stücks
//     aus den letzten Werten des vorigen Stücks besteht (kein Umbruch im Ring nötig),
//   - Schleifen sind ausgerollt, mit vier unabhängigen Summen (FPU-Latenz verstecken).
//   - Last: geschätzt 65 bis 85 %, am Gerät zu messen (Durchsicht 2, last-L1; als harte
//     Untergrenze bei einem Befehl je Takt rund 61 bis 65 %). Nichts davon ist gemessen.
//   - Stufe 2 ist durch Ladebefehle begrenzt, nicht durch Rechenbefehle: je Ausgabewert
//     96 Daten- und 48 Koeffizientenwerte, aber der M33 hat nur 32 Gleitkommaregister, die
//     Koeffizienten bleiben nicht alle in Registern (laut Durchsicht 2 werden etwa 22
//     davon je Ausgabewert neu geladen; Disassembly dort nicht nachgeprüft, hier auch nicht).
//     Das ist kein Fehler. Zeigt die Messung über 85 % Last, ist das Halbband (FM_HALBBAND=1,
//     nur 24 Koeffizienten) der erste Hebel (Durchsicht 2, last-N2, filter-N3).

#include "dsp.h"
#include <math.h>
#include <string.h>

#if defined(__arm__)
#include "pico.h"
#else
#define __not_in_flash_func(f) f  // PC-Test
#endif

#define N1 192
#define B1 (N1 / 8)  // 24 Bytes im Fenster
// FM_HALBBAND: 0 = Stufe 2 wie bisher (96 Abgriffe), 1 = Halbband mit 97 Abgriffen
// (CMake-Option FM_HALBBAND, siehe README); Vorgabe 0
#ifndef FM_HALBBAND
#define FM_HALBBAND 0
#endif
#if FM_HALBBAND
#define N2 97
#define M2 ((N2 - 1) / 2)  // Mitte (48)
#define NP ((N2 - 1) / 4)  // Paare mit Koeffizient ungleich null (24)
#else
#define N2 96
#endif
#define FS_PDM 3072000.0f
#define FS_MITTE 384000.0f
#define GRENZE1 130000.0f
#define GRENZE2 96000.0f
// +6 dB: Rauschen des Mikros liegt dann über dem LSB; Vollausschlag bei 1 kHz erst
// ab ~114 dB SPL, bei 40-60 kHz schon ab ~106 dB SPL (aus dem Frequenzgang im
// Datenblatt abgelesen, nicht gemessen)
#define VERSTAERKUNG 2.0f
// Bytes je Durchgang (dsp_verarbeiten teilt längere Eingaben auf)
#define STUECK 256

// tab1[v][k]: Beitrag von Byte v an Fensterstelle k (0 = ältestes, B1-1 = neuestes);
// Zeile auf 32 Werte aufgefüllt, damit die Adresse ein Schieben ist.
static float tab1[256][32];

static float h2[N2];
#if FM_HALBBAND
static float hb[NP];   // hb[j] = h2[M2 + 2j + 1]: die Koeffizienten im Abstand 1, 3, 5, ... von der Mitte
static float hmitte;
#endif
static uint8_t arbeit1[B1 + STUECK];      // [0..B1) = letzte Bytes des vorigen Stücks
static float arbeit2[N2 + STUECK];        // [0..N2) = letzte Stufe-1-Werte des vorigen Stücks
static int phase2;                        // Stufe-1-Werte seit der letzten Ausgabe (0 oder 1)

static float dc_x, dc_y;

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

static void entwerfen(float *h, int n, float fc, float fs) {
    double summe = 0;
    double mitte = (n - 1) / 2.0;
    for (int i = 0; i < n; i++) {
        double x = i - mitte;
        double s = (x == 0) ? 2.0 * fc / fs : sin(2.0 * M_PI * fc / fs * x) / (M_PI * x);
        double w = 0.42 - 0.5 * cos(2.0 * M_PI * i / (n - 1)) + 0.08 * cos(4.0 * M_PI * i / (n - 1));
        h[i] = (float)(s * w);
        summe += h[i];
    }
    for (int i = 0; i < n; i++) h[i] = (float)(h[i] / summe);
}

void dsp_init(void) {
    // static: liegt nicht auf dem knappen Stapel von Kern 1
    static float h1[N1];
    entwerfen(h1, N1, GRENZE1, FS_PDM);
    // Byte j (0 = neuestes) hat die Abgriffe 8j..8j+7; Bit 0 = neuestes Bit im Byte.
    // Fensterstelle k = B1-1-j.
    for (int j = 0; j < B1; j++) {
        int k = B1 - 1 - j;
        for (int v = 0; v < 256; v++) {
            float s = 0;
            for (int b = 0; b < 8; b++) s += h1[8 * j + b] * (((v >> b) & 1) ? 1.0f : -1.0f);
            tab1[v][k] = s;
        }
    }
    entwerfen(h2, N2, GRENZE2, FS_MITTE);
#if FM_HALBBAND
    // Die Koeffizienten im geraden Abstand von der Mitte sind (bis auf Rundung ~1e-16) null und entfallen.
    hmitte = h2[M2];
    for (int j = 0; j < NP; j++) hb[j] = h2[M2 + 2 * j + 1];
#endif
    memset(arbeit1, 0x55, B1);  // Ruhe = abwechselnd 0/1
    memset(arbeit2, 0, sizeof(float) * N2);
    phase2 = 0;
    dc_x = dc_y = 0;
}

// ein Stück (c <= STUECK Bytes) rechnen
static int __not_in_flash_func(stueck)(const uint8_t *pdm, int c, int16_t *out) {
    memcpy(&arbeit1[B1], pdm, (size_t)c);

    // Stufe 1: je Byte ein Wert mit 384 kHz. Fenster = arbeit1[i+1 .. i+B1].
    for (int i = 0; i < c; i++) {
        const uint8_t *w = &arbeit1[i + 1];
        float a0 = 0, a1 = 0, a2 = 0, a3 = 0;
#pragma GCC unroll 24
        for (int k = 0; k < B1; k += 4) {
            a0 += tab1[w[k]][k];
            a1 += tab1[w[k + 1]][k + 1];
            a2 += tab1[w[k + 2]][k + 2];
            a3 += tab1[w[k + 3]][k + 3];
        }
        arbeit2[N2 + i] = (a0 + a1) + (a2 + a3);
    }
    memmove(arbeit1, &arbeit1[c], B1);  // Rest für das nächste Stück nach vorn (überlappt bei c < B1)

    // Stufe 2: jeder zweite Wert wird ausgegeben. Der Wert i erzeugt eine Ausgabe,
    // wenn phase2 + i + 1 gerade ist. Fenster = arbeit2[i+1 .. i+N2], ältester zuerst.
    int m = 0;
    for (int i = (phase2 == 1) ? 0 : 1; i < c; i += 2) {
        const float *x = &arbeit2[i + 1];
#if FM_HALBBAND
        float y0 = hmitte * x[M2], y1 = 0, y2 = 0, y3 = 0;
#pragma GCC unroll 6
        for (int j = 0; j < NP; j += 4) {
            y0 += hb[j] * (x[M2 - 1 - 2 * j] + x[M2 + 1 + 2 * j]);
            y1 += hb[j + 1] * (x[M2 - 3 - 2 * j] + x[M2 + 3 + 2 * j]);
            y2 += hb[j + 2] * (x[M2 - 5 - 2 * j] + x[M2 + 5 + 2 * j]);
            y3 += hb[j + 3] * (x[M2 - 7 - 2 * j] + x[M2 + 7 + 2 * j]);
        }
#else
        float y0 = 0, y1 = 0, y2 = 0, y3 = 0;
#pragma GCC unroll 12
        for (int k = 0; k < N2 / 2; k += 4) {
            y0 += h2[k] * (x[k] + x[N2 - 1 - k]);
            y1 += h2[k + 1] * (x[k + 1] + x[N2 - 2 - k]);
            y2 += h2[k + 2] * (x[k + 2] + x[N2 - 3 - k]);
            y3 += h2[k + 3] * (x[k + 3] + x[N2 - 4 - k]);
        }
#endif
        float y = (y0 + y1) + (y2 + y3);

        // Gleichanteil weg (Grenze ~150 Hz)
        float d = y - dc_x + 0.995f * dc_y;
        dc_x = y;
        dc_y = d;

        float s = d * (VERSTAERKUNG * 32767.0f);
        if (s > 32767.0f) s = 32767.0f;
        if (s < -32768.0f) s = -32768.0f;
        // runden ohne Bibliotheksaufruf: s + 32768,5 liegt in [0,5; 65536,5), Abschneiden = Abrunden
        out[m++] = (int16_t)((int)(s + 32768.5f) - 32768);
    }
    phase2 = (phase2 + c) & 1;
    memmove(arbeit2, &arbeit2[c], sizeof(float) * N2);  // überlappt bei c < N2
    return m;
}

int __not_in_flash_func(dsp_verarbeiten)(const uint8_t *pdm, int n, int16_t *out) {
    int m = 0;
    while (n > 0) {
        int c = n < STUECK ? n : STUECK;
        m += stueck(pdm, c, out + m);
        pdm += c;
        n -= c;
    }
    return m;
}
