// Prüft das Filter am PC. Vier Gruppen:
//   1. Sinus -> Sigma-Delta (2. Ordnung) -> PDM -> dsp -> Pegel (Durchlass und Sperrbereich),
//   2. Zahl der Ausgabewerte,
//   3. Stückelung: in Stücken verarbeitet muss Byte für Byte dasselbe herauskommen wie am Stück,
//   4. Vergleich mit einer schlichten Referenzrechnung in double (volle Faltung, ohne
//      Halbband-Abkürzung, mit denselben Entwurfsformeln) samt Sättigung und Rundung.
// Die Grenzen sind eng gezogen: Ein Fehler im Filter (Koeffizient, Index, Vorzeichen, Rundung,
// Sättigung, Verstärkung, Fensterlage) soll auffallen (Durchsicht 2, filter-F4).
// Bauen und Starten (beide Fassungen des Filters):
//   gcc -O2 -Wall -o t test/dsp_test.c dsp.c -lm && ./t
//   gcc -O2 -Wall -DFM_HALBBAND=1 -o t test/dsp_test.c dsp.c -lm && ./t
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include "../dsp.h"

#ifndef FM_HALBBAND
#define FM_HALBBAND 0
#endif

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

#define FS 3072000.0
#define FS_AUS 192000.0
#define SEK 0.05

// Daten des Filters, hier unabhängig vom Quelltext der Firmware noch einmal angegeben
#define N1 192
#define B1 (N1 / 8)
#if FM_HALBBAND
#define N2 97
#else
#define N2 96
#endif

static int fehler = 0;

static void pruefe(int ok, const char *was, const char *detail) {
    printf("%-62s %s  %s\n", was, ok ? "ok" : "FEHLER", detail);
    fehler += !ok;
}

// ---------- Eingangssignale ----------

// Sinus mit Amplitude amp (0..1) als PDM-Strom (Sigma-Delta 2. Ordnung), MSB zuerst
static uint8_t *sinus_pdm(double f, double amp, int nbytes) {
    int bits = nbytes * 8;
    uint8_t *pdm = calloc(nbytes, 1);
    double i1 = 0, i2 = 0, y = 0;
    for (int n = 0; n < bits; n++) {
        double x = amp * sin(2 * M_PI * f * n / FS);
        i1 += x - y;
        i2 += i1 - y;
        int bit = i2 >= 0;
        y = bit ? 1.0 : -1.0;
        if (bit) pdm[n / 8] |= (uint8_t)(0x80 >> (n % 8));
    }
    return pdm;
}

static uint32_t zufall_zustand = 2463534242u;
static uint32_t zufall(void) {
    zufall_zustand ^= zufall_zustand << 13;
    zufall_zustand ^= zufall_zustand >> 17;
    zufall_zustand ^= zufall_zustand << 5;
    return zufall_zustand;
}

static double pegel_db(double f, double amp) {
    int nbytes = (int)(FS * SEK) / 8;
    uint8_t *pdm = sinus_pdm(f, amp, nbytes);
    int16_t *aus = malloc(sizeof(int16_t) * nbytes / 2);
    dsp_init();
    int m = dsp_verarbeiten(pdm, nbytes, aus);
    // Frequenz nach der Dezimierung (Spiegelung um Vielfache von 192 kHz)
    double fa = fmod(f, FS_AUS);
    if (fa > FS_AUS / 2) fa = FS_AUS - fa;
    // erstes Viertel (Einschwingen) weglassen, Amplitude genau bei fa messen
    double re = 0, im = 0;
    int start = m / 4;
    for (int i = start; i < m; i++) {
        re += aus[i] * cos(2 * M_PI * fa * i / FS_AUS);
        im += aus[i] * sin(2 * M_PI * fa * i / FS_AUS);
    }
    double a = 2 * sqrt(re * re + im * im) / (m - start) / 32768.0;
    free(pdm);
    free(aus);
    // Verstärkung 2 herausrechnen, auf die Eingangsamplitude beziehen
    return 20 * log10(a / 2.0 / amp);
}

// ---------- Referenzrechnung in double ----------

static void entwerfen_ref(double *h, int n, double fc, double fs) {
    double summe = 0;
    double mitte = (n - 1) / 2.0;
    for (int i = 0; i < n; i++) {
        double x = i - mitte;
        double s = (x == 0) ? 2.0 * fc / fs : sin(2.0 * M_PI * fc / fs * x) / (M_PI * x);
        double w = 0.42 - 0.5 * cos(2.0 * M_PI * i / (n - 1)) + 0.08 * cos(4.0 * M_PI * i / (n - 1));
        h[i] = s * w;
        summe += h[i];
    }
    for (int i = 0; i < n; i++) h[i] /= summe;
}

// Rechnet n PDM-Bytes von Null an (Zustand wie nach dsp_init) und liefert die Werte
// vor Sättigung und Rundung (also in LSB als double). Gibt die Anzahl zurück.
static int referenz(const uint8_t *pdm, int n, double *s_aus) {
    static double h1[N1], h2[N2];
    entwerfen_ref(h1, N1, 130000.0, FS);
    entwerfen_ref(h2, N2, 96000.0, 384000.0);
    int gesamt = B1 + n;                    // Vorlauf: B1 Bytes 0x55 (Ruhe)
    signed char *bit = malloc((size_t)gesamt * 8);
    for (int b = 0; b < gesamt; b++) {
        uint8_t v = b < B1 ? 0x55 : pdm[b - B1];
        for (int k = 0; k < 8; k++) bit[b * 8 + k] = (v >> (7 - k)) & 1 ? 1 : -1;  // MSB zuerst
    }
    double *v1 = malloc(sizeof(double) * (size_t)(n + N2));
    for (int i = 0; i < N2; i++) v1[i] = 0;
    for (int g = 0; g < n; g++) {
        int t = (B1 + g) * 8 + 7;           // neuestes Bit des Bytes g
        double s = 0;
        for (int m = 0; m < N1; m++) s += h1[m] * bit[t - m];
        v1[N2 + g] = s;
    }
    double dc_x = 0, dc_y = 0;
    int m = 0;
    for (int g = 1; g < n; g += 2) {        // jede zweite Stufe-1-Wert, beginnend mit dem zweiten
        double y = 0;
        for (int k = 0; k < N2; k++) y += h2[k] * v1[N2 + g - k];
        double d = y - dc_x + 0.995 * dc_y;
        dc_x = y;
        dc_y = d;
        s_aus[m++] = d * 2.0 * 32767.0;
    }
    free(bit);
    free(v1);
    return m;
}

static double begrenzt(double s) {
    if (s > 32767.0) return 32767.0;
    if (s < -32768.0) return -32768.0;
    return s;
}

// dsp gegen Referenz. Prüft: Anzahl, größte Abweichung zum gerundeten Wert (höchstens 1 LSB),
// größte Abweichung zum ungerundeten Wert (Rundung auf nächste ganze Zahl: höchstens 0,5 plus
// Rechenfehler der Gleitkommarechnung) und den mittleren Fehler (Abschneiden statt Runden
// würde -0,5 ergeben). Gibt die Ausgabe zurück (vom Aufrufer freizugeben).
#define TOL_UNGERUNDET 0.60
#define TOL_MITTEL 0.10
static int16_t *vergleiche(const char *was, const uint8_t *pdm, int n, int *m_aus) {
    double *ref = malloc(sizeof(double) * (size_t)(n / 2 + 1));
    int16_t *aus = malloc(sizeof(int16_t) * (size_t)(n / 2 + 1));
    int mr = referenz(pdm, n, ref);
    dsp_init();
    int m = dsp_verarbeiten(pdm, n, aus);
    double maxg = 0, maxu = 0, summe = 0;
    int ok = (m == mr);
    if (ok) {
        for (int i = 0; i < m; i++) {
            double r = begrenzt(ref[i]);
            double dg = fabs(aus[i] - floor(r + 0.5));
            double du = fabs(aus[i] - r);
            if (dg > maxg) maxg = dg;
            if (du > maxu) maxu = du;
            summe += aus[i] - r;
        }
    }
    double mittel = m > 0 ? summe / m : 0;
    char detail[160];
    snprintf(detail, sizeof detail, "(%d Werte, max. %.0f LSB gerundet, %.3f LSB ungerundet, Mittel %+.3f)",
             m, maxg, maxu, mittel);
    ok = ok && maxg <= 1.0 && maxu <= TOL_UNGERUNDET && fabs(mittel) <= TOL_MITTEL;
    pruefe(ok, was, ok || m == mr ? detail : "Anzahl weicht von der Referenz ab");
    free(ref);
    if (m_aus) *m_aus = m;
    return aus;
}

// ---------- Prüfungen ----------

static void pruefe_pegel(void) {
    // Durchlass eng (Verstärkung 1,8 statt 2,0 fiele mit -0,9 dB auf), Sperrbereich: Grenze
    // etwa 5 dB unter dem gemessenen Wert, nicht enger als -85 dB (der Testmodulator 2. Ordnung
    // hat bei ~300 kHz einen Rauschboden um -78 dB).
    struct { double f, min_db, max_db; const char *was; } faelle[] = {
        {1000,   -0.5, 0.5, "1 kHz"},
        {20000,  -0.3, 0.3, "20 kHz Durchlass"},
        {40000,  -0.3, 0.3, "40 kHz (HC-SR04)"},
        {60000,  -0.3, 0.3, "60 kHz"},
        {80000,  -3.0, 1.0, "80 kHz Rand"},
        {100000, -19.0, -15.0, "100 kHz (gespiegelt auf 92 kHz)"},
        {105000, -200, -40.0, "105 kHz (gespiegelt auf 87 kHz)"},
        {110000, -200, -60.0, "110 kHz (gespiegelt auf 82 kHz)"},
        {130000, -200, -75.0, "130 kHz (würde auf 62 kHz spiegeln)"},
        {180000, -200, -80.0, "180 kHz"},
        {250000, -200, -85.0, "250 kHz (würde auf 58 kHz spiegeln)"},
        {420000, -200, -80.0, "420 kHz"},
    };
    for (unsigned i = 0; i < sizeof faelle / sizeof faelle[0]; i++) {
        double db = pegel_db(faelle[i].f, 0.25);
        char detail[48];
        snprintf(detail, sizeof detail, "%7.1f dB (erlaubt %.1f bis %.1f)", db, faelle[i].min_db, faelle[i].max_db);
        pruefe(db >= faelle[i].min_db && db <= faelle[i].max_db, faelle[i].was, detail);
    }
}

static void pruefe_anzahl(void) {
    int groessen[] = {2, 4, 6, 254, 256, 258, 1000, 5000, 5001};
    int ok = 1;
    char detail[96] = "";
    uint8_t *pdm = malloc(6000);
    for (int i = 0; i < 6000; i++) pdm[i] = (uint8_t)zufall();
    int16_t *aus = malloc(sizeof(int16_t) * 6000);
    for (unsigned i = 0; i < sizeof groessen / sizeof groessen[0]; i++) {
        dsp_init();
        int m = dsp_verarbeiten(pdm, groessen[i], aus);
        if (m != groessen[i] / 2) {
            ok = 0;
            snprintf(detail, sizeof detail, "n = %d: %d Werte statt %d", groessen[i], m, groessen[i] / 2);
        }
    }
    pruefe(ok, "Anzahl der Ausgabewerte = n / 2", detail);
    free(pdm);
    free(aus);
}

// in Stücken verarbeiten; art: >0 feste Stückgröße, 0 = zufällig 1..512
static int stueckweise(const uint8_t *pdm, int n, int art, int16_t *aus) {
    int m = 0;
    dsp_init();
    for (int i = 0; i < n;) {
        int c = art > 0 ? art : 1 + (int)(zufall() % 512);
        if (i + c > n) c = n - i;
        m += dsp_verarbeiten(pdm + i, c, aus + m);
        i += c;
    }
    return m;
}

static void pruefe_stueckelung(void) {
    int n = 6000;
    uint8_t *pdm = sinus_pdm(37000.0, 0.5, n);
    for (int i = n / 2; i < n; i++) pdm[i] = (uint8_t)zufall();   // zweite Hälfte Zufall
    int16_t *ganz = malloc(sizeof(int16_t) * (size_t)n);
    int16_t *teil = malloc(sizeof(int16_t) * (size_t)n);
    dsp_init();
    int mg = dsp_verarbeiten(pdm, n, ganz);
    struct { int art; const char *was; } fall[] = {
        {2, "Stückelung 2 Byte = am Stück"},
        {256, "Stückelung 256 Byte = am Stück"},
        {1000, "Stückelung 1000 Byte = am Stück"},
        {3, "Stückelung 3 Byte (ungerade) = am Stück"},
        {0, "Stückelung gemischt 1..512 = am Stück"},
    };
    for (unsigned i = 0; i < sizeof fall / sizeof fall[0]; i++) {
        memset(teil, 0x77, sizeof(int16_t) * (size_t)n);
        int mt = stueckweise(pdm, n, fall[i].art, teil);
        int ok = mt == mg && memcmp(ganz, teil, sizeof(int16_t) * (size_t)mg) == 0;
        char detail[64];
        snprintf(detail, sizeof detail, "(%d Werte)", mt);
        pruefe(ok, fall[i].was, detail);
    }
    free(pdm);
    free(ganz);
    free(teil);
}

static void pruefe_referenz(void) {
    int n = 12000;
    uint8_t *pdm = malloc((size_t)n);
    int m;

    for (int i = 0; i < n; i++) pdm[i] = (uint8_t)zufall();
    free(vergleiche("Referenz: Zufall", pdm, n, NULL));

    memset(pdm, 0x00, (size_t)n);
    free(vergleiche("Referenz: nur Nullen", pdm, n, NULL));

    memset(pdm, 0xFF, (size_t)n);
    free(vergleiche("Referenz: nur Einsen", pdm, n, NULL));

    for (int i = 0; i < n; i++) pdm[i] = ((i / 3) & 1) ? 0xFF : 0x00;
    free(vergleiche("Referenz: Rechteck 3 Byte", pdm, n, NULL));

    for (int i = 0; i < n; i++) pdm[i] = ((i / 7) & 1) ? 0xFF : 0x00;
    free(vergleiche("Referenz: Rechteck 7 Byte", pdm, n, NULL));

    for (int i = 0; i < n; i++) pdm[i] = ((i / 400) & 1) ? 0xFF : 0x00;
    free(vergleiche("Referenz: lange Läufe (400 Byte)", pdm, n, NULL));

    for (int i = 0; i < n; i++) pdm[i] = (uint8_t)(0x55 ^ ((i / 500) & 1 ? 0xFF : 0x00));
    free(vergleiche("Referenz: Ruhemuster 0x55 / 0xAA", pdm, n, NULL));

    free(pdm);
    pdm = sinus_pdm(40000.0, 0.5, n);
    free(vergleiche("Referenz: Sinus 40 kHz", pdm, n, NULL));
    free(pdm);
    pdm = sinus_pdm(97000.0, 0.5, n);
    free(vergleiche("Referenz: Sinus 97 kHz (Rückfaltung)", pdm, n, NULL));
    free(pdm);

    // Sättigung: Rechteck mit 20 Byte Vollaussteuerung, ein Teil der Werte muss begrenzt werden
    n = 4000;
    pdm = malloc((size_t)n);
    for (int i = 0; i < n; i++) pdm[i] = ((i / 20) & 1) ? 0xFF : 0x00;
    int16_t *aus = vergleiche("Referenz: Rechteck 20 Byte (Sättigung)", pdm, n, &m);
    double *ref = malloc(sizeof(double) * (size_t)(n / 2 + 1));
    int mr = referenz(pdm, n, ref);
    int16_t mn = 0, mx = 0;
    int oben = 0, unten = 0, sicher_oben = 0, sicher_unten = 0;
    for (int i = 0; i < m; i++) {
        if (aus[i] < mn) mn = aus[i];
        if (aus[i] > mx) mx = aus[i];
        oben += aus[i] == 32767;
        unten += aus[i] == -32768;
    }
    for (int i = 0; i < mr; i++) {
        sicher_oben += ref[i] >= 32768.0;    // muss sicher begrenzt werden
        sicher_unten += ref[i] <= -32769.0;
    }
    char detail[96];
    snprintf(detail, sizeof detail, "(Minimum %d, Maximum %d)", mn, mx);
    pruefe(mn == -32768 && mx == 32767, "Sättigung: Minimum -32768 und Maximum 32767", detail);
    snprintf(detail, sizeof detail, "(oben %d >= %d, unten %d >= %d)", oben, sicher_oben, unten, sicher_unten);
    pruefe(oben >= sicher_oben && unten >= sicher_unten && sicher_oben > 0 && sicher_unten > 0,
           "Sättigung: Zahl der begrenzten Werte gegen Referenz", detail);
    free(aus);
    free(ref);
    free(pdm);
}

int main(void) {
    printf("Filter Stufe 2: %s\n", FM_HALBBAND ? "Halbband mit 97 Abgriffen (FM_HALBBAND=1)" : "96 Abgriffe (Vorgabe)");
    pruefe_pegel();
    pruefe_anzahl();
    pruefe_stueckelung();
    pruefe_referenz();
    printf("%d Fehler\n", fehler);
    return fehler != 0;
}
