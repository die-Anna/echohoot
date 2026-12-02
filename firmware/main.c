// EchoHoot (Fledermaus-Detektor): Pico 2 liest ein SPH0641LU4H-1 und schickt 192 kHz per USB.
//
// Kern 1: PIO erzeugt den PDM-Takt und liest die Bits, DMA schreibt sie in einen
//         Ringpuffer, das Filter (dsp.c) macht daraus 16-Bit-Werte, die in Blöcke
//         zu 252 Werten wandern.
// Kern 0: USB (TinyUSB, herstellerspezifische Schnittstelle), Blöcke verschicken.

#include <stdio.h>
#include <string.h>

#include "pico/stdlib.h"
#include "pico/multicore.h"
#include "hardware/clocks.h"
#include "hardware/dma.h"
#include "hardware/pio.h"
#include "hardware/vreg.h"
#include "hardware/sync.h"
#include "tusb.h"

#include "dsp.h"
#include "fledermaus.h"
#include "pdm.pio.h"

// 153,6 MHz: lässt sich aus 12 MHz genau erzeugen (VCO 1536 MHz ÷ 5 ÷ 2)
// und ergibt mit ganzzahligen Teilern genau die PDM-Takte.
#define SYS_KHZ 153600
#define TEILER_START 50  // 153,6 MHz / (2 × 50) = 1,536 MHz, Standardmodus
#define TEILER_ULTRA 25  // 153,6 MHz / (2 × 25) = 3,072 MHz, Ultraschallmodus

// ---- Ringpuffer für die PDM-Wörter (DMA schreibt endlos im Kreis) ----
#define RING_WORTE 1024  // 4 KiB ≈ 10,7 ms
// Ist die letzte Abfrage der DMA-Position länger her, kann der Ring mehrfach überrundet sein.
#define ABFRAGE_MAX_US 10000
static uint32_t ring[RING_WORTE] __attribute__((aligned(RING_WORTE * 4)));
static int dma_kanal;

// ---- Blockschlange Kern 1 -> Kern 0 ----
#define SCHLANGE 64  // 64 × 1,3 ms ≈ 84 ms Puffer
typedef struct {
    uint8_t b[FM_BLOCK_BYTES];
} block_t;
static block_t schlange[SCHLANGE];
static volatile uint32_t schreib_idx;  // nur Kern 1
static volatile uint32_t lese_idx;     // nur Kern 0

static volatile bool streamen;
static volatile uint32_t verloren;  // Blöcke, die nicht in die Schlange passten
static volatile uint32_t ring_knapp;     // Warnung: Ring zu mehr als halb voll (nichts verloren)
static volatile uint32_t ring_verworfen;  // Ring übergelaufen, Daten verworfen (Flag im Block)
static volatile bool block_verwerfen;  // Kern 0 -> Kern 1: angefangenen Block fallen lassen
static volatile uint32_t last_prozent;

// ------------------------------------------------------------------ Kern 1

static void pdm_starten(PIO pio, uint sm) {
    uint offset = pio_add_program(pio, &pdm_mic_program);
    pdm_mic_program_init(pio, sm, offset, PIN_MIC_CLOCK, PIN_MIC_DATA, TEILER_START);

    dma_kanal = dma_claim_unused_channel(true);
    dma_channel_config c = dma_channel_get_default_config(dma_kanal);
    channel_config_set_transfer_data_size(&c, DMA_SIZE_32);
    channel_config_set_read_increment(&c, false);
    channel_config_set_write_increment(&c, true);
    channel_config_set_ring(&c, true, __builtin_ctz(sizeof ring));
    channel_config_set_dreq(&c, pio_get_dreq(pio, sm, false));
    dma_channel_configure(dma_kanal, &c, ring, &pio->rxf[sm],
                          dma_encode_endless_transfer_count(), true);

    pio_sm_set_enabled(pio, sm, true);
}

static inline uint32_t ring_schreibpos(void) {
    return ((uint32_t)dma_hw->ch[dma_kanal].write_addr - (uint32_t)ring) / 4;
}

static void kern1(void) {
    PIO pio = pio0;
    uint sm = 0;

    dsp_init();
    pdm_starten(pio, sm);
    // Datenblatt: nicht direkt im Ultraschallmodus einschalten.
    // Erst Standardmodus, Einschaltzeit max. 50 ms abwarten, dann umschalten.
    sleep_ms(60);
    pio_sm_set_clkdiv_int_frac(pio, sm, TEILER_ULTRA, 0);
    pio_sm_clkdiv_restart(pio, sm);  // Teilerphase neu, damit der neue Takt sofort gilt
    sleep_ms(20);  // Moduswechsel max. 10 ms, dazu Einschwingen der Filter

    uint32_t lese = ring_schreibpos();
    uint32_t letzte_schreib = lese;
    uint32_t rueckstand = 0;  // ungelesene Wörter im Ring, fortlaufend mitgezählt
    uint32_t letzte_zeit = time_us_32();
    bool knapp = false;
    uint32_t nummer = 0;
    uint16_t flags = 0;
    int fuellung = 0;
    block_t *blk = NULL;
    uint8_t bytes[4 * 64];
    int16_t werte[sizeof bytes / 2];
    uint64_t arbeit_us = 0, seit = time_us_64();

    while (true) {
        // Überlauf erkennen: Die DMA-Schreibposition kennt nur den Stand modulo Ring.
        // Darum werden die Fortschritte zwischen zwei Abfragen aufsummiert (rueckstand).
        // Wird der Rückstand größer als 3/4 Ring, wäre der älteste Teil bald überschrieben:
        // dann gezielt neu aufsetzen, statt Daten unbemerkt zu verfälschen. Liegt die
        // letzte Abfrage länger zurück als der Ring dauert, ist nicht mehr zu sagen, wie oft
        // die DMA überrundet hat: ebenfalls Überlauf.
        uint32_t schreib = ring_schreibpos();
        uint32_t jetzt32 = time_us_32();
        rueckstand += (schreib - letzte_schreib) % RING_WORTE;
        letzte_schreib = schreib;
        bool zu_spaet = (uint32_t)(jetzt32 - letzte_zeit) > ABFRAGE_MAX_US;
        letzte_zeit = jetzt32;

        if (rueckstand > RING_WORTE / 2) {  // nur Warnung, noch nichts verloren
            if (!knapp) ring_knapp++;
            knapp = true;
        } else if (rueckstand < RING_WORTE / 4) {
            knapp = false;
        }

        if (rueckstand > RING_WORTE * 3 / 4 || zu_spaet) {
            // Daten verwerfen: Lesezeiger an die DMA heranholen, Filterverlauf bleibt,
            // angefangenen Block fallen lassen, Laufnummer um die verlorenen Blöcke erhöhen
            uint32_t verloren_werte = rueckstand * 2 + (uint32_t)fuellung;  // 32 Bit = 2 Werte
            nummer += (verloren_werte + FM_WERTE_JE_BLOCK - 1) / FM_WERTE_JE_BLOCK;
            if (verloren_werte == 0) nummer++;
            lese = schreib;
            rueckstand = 0;
            blk = NULL;
            fuellung = 0;
            flags |= FM_FLAG_UEBERLAUF;
            ring_verworfen++;
            knapp = false;
            continue;
        }
        if (rueckstand < 64) continue;

        uint64_t t0 = time_us_64();
        // 64 Wörter = 256 Bytes = 128 Werte
        for (int i = 0; i < 64; i++) {
            uint32_t w = ring[lese];
            lese = (lese + 1) % RING_WORTE;
            bytes[4 * i + 0] = (uint8_t)(w >> 24);
            bytes[4 * i + 1] = (uint8_t)(w >> 16);
            bytes[4 * i + 2] = (uint8_t)(w >> 8);
            bytes[4 * i + 3] = (uint8_t)w;
        }
        rueckstand -= 64;
        int n = dsp_verarbeiten(bytes, sizeof bytes, werte);

        for (int i = 0; i < n; i++) {
            if (block_verwerfen) {  // START von Kern 0: halb gefüllten Block nicht mitschicken
                block_verwerfen = false;
                blk = NULL;
                fuellung = 0;
                flags = 0;
            }
            if (blk == NULL) {
                blk = &schlange[schreib_idx % SCHLANGE];
                fuellung = 0;
            }
            uint8_t *p = &blk->b[FM_KOPF_BYTES + 2 * fuellung];
            p[0] = (uint8_t)werte[i];
            p[1] = (uint8_t)((uint16_t)werte[i] >> 8);
            if (++fuellung < FM_WERTE_JE_BLOCK) continue;

            // Block fertig: Kopf schreiben und einreihen (oder verwerfen)
            uint8_t *k = blk->b;
            k[0] = FM_KENNUNG & 0xFF;
            k[1] = FM_KENNUNG >> 8;
            k[2] = (uint8_t)nummer;
            k[3] = (uint8_t)(nummer >> 8);
            k[4] = (uint8_t)flags;
            k[5] = (uint8_t)(flags >> 8);
            k[6] = FM_WERTE_JE_BLOCK;
            k[7] = 0;
            nummer++;
            blk = NULL;
            if (!streamen) {
                flags = 0;
                continue;  // niemand hört zu: Block bleibt einfach liegen
            }
            if (schreib_idx - lese_idx >= SCHLANGE - 1) {
                verloren++;  // Laufnummer zählt trotzdem weiter -> App sieht die Lücke
                flags |= FM_FLAG_UEBERLAUF;
                continue;
            }
            __dmb();
            schreib_idx++;
            flags = 0;
        }

        arbeit_us += time_us_64() - t0;
        uint64_t jetzt = time_us_64();
        if (jetzt - seit >= 1000000) {
            last_prozent = (uint32_t)(arbeit_us * 100 / (jetzt - seit));
            arbeit_us = 0;
            seit = jetzt;
        }
    }
}

// ------------------------------------------------------------------ Kern 0, USB

static void bloecke_senden(void) {
    // Nach einem Bus-Reset ist der Vendor-Endpunkt zu, bis der Host SET_CONFIGURATION neu
    // schickt (TinyUSB leert und schließt ihn im Reset). Dort nichts hineinschreiben.
    // Bewusst tud_vendor_mounted() und nicht tud_ready(): tud_ready() kann nach einem
    // Bus-Glitch im Zustand "suspendiert" hängen bleiben und würde dann dauerhaft sperren.
    // Das schützt erst ab dem Zeitpunkt, an dem tud_task() das Reset-Ereignis abgearbeitet hat:
    // Der Treiber löscht die Endpunkte schon im Interrupt, vendord_reset (ep_addr = 0) läuft aber
    // erst in tud_task(). Fällt der Reset genau zwischen tud_task() und das Schreiben unten, bleibt
    // ein winziges Zeitfenster (Mikrosekunden, nur bei einem Bus-Reset während des Streamens);
    // nicht behandelt, vor dieser Prüfung bestand dieselbe Lücke (Durchsicht 2, usb-P1).
    // Die Schlange läuft währenddessen voll (Zähler "verloren", Überlauf-Flag), danach kommt
    // ein Schub mit bis zu etwa 84 ms alten Blöcken; das ordnet die App über die Laufnummer ein.
    if (!tud_vendor_mounted()) return;
    bool gesendet = false;
    while (lese_idx != schreib_idx && tud_vendor_write_available() >= FM_BLOCK_BYTES) {
        __dmb();
        tud_vendor_write(schlange[lese_idx % SCHLANGE].b, FM_BLOCK_BYTES);
        lese_idx++;
        gesendet = true;
    }
    if (gesendet) tud_vendor_write_flush();
}

bool tud_vendor_control_xfer_cb(uint8_t rhport, uint8_t stage, tusb_control_request_t const *req) {
    if (stage != CONTROL_STAGE_SETUP) return true;
    if (req->bmRequestType_bit.type != TUSB_REQ_TYPE_VENDOR) return false;

    switch (req->bRequest) {
        case FM_REQ_MICROSOFT: {
            if (req->wIndex != 7) return false;  // 7 = MS_OS_20_DESCRIPTOR_INDEX
            uint16_t n;
            uint8_t const *d = fm_ms_os_20(&n);
            return tud_control_xfer(rhport, req, (void *)(uintptr_t)d, n);
        }
        case FM_REQ_START:
            // Alte Blöcke verwerfen: die Schlange (lese_idx) und den halb gefüllten Block
            // von Kern 1 (nur Kern 1 darf blk anfassen, daher über ein Flag).
            // Den TinyUSB-Sendepuffer zu leeren geht in dieser TinyUSB-Version nicht
            // (kein tud_vendor_write_clear); dort liegen höchstens 9 Blöcke (64er-Bau 8) ≈ 12 ms,
            // lückenlos nummeriert, die die App ohnehin an der Laufnummer einordnet.
            lese_idx = schreib_idx;
            block_verwerfen = true;
            streamen = true;
            return tud_control_status(rhport, req);
        case FM_REQ_STOP:
            streamen = false;
            return tud_control_status(rhport, req);
        case FM_REQ_INFO: {
            static uint8_t info[16];
            memcpy(info, "FLDM", 4);
            info[4] = 1;   // Protokollversion
            info[5] = 16;  // Bits
            info[6] = FM_WERTE_JE_BLOCK;
            info[7] = 0;
            uint32_t r = FM_ABTASTRATE, t = FM_PDM_TAKT;
            memcpy(&info[8], &r, 4);  // RP2350 ist Little Endian
            memcpy(&info[12], &t, 4);
            return tud_control_xfer(rhport, req, info, sizeof info);
        }
        case FM_REQ_STATUS: {
            if (req->bmRequestType_bit.direction != TUSB_DIR_IN) return false;
            // Dieselben Zähler wie in der Sekundenzeile. Geschrieben nur von Kern 1, hier nur
            // gelesen (32-Bit-Zugriffe sind am M33 unteilbar); die Last wird nur einmal je
            // Sekunde neu berechnet, die Werte können also um bis zu eine Sekunde gegeneinander
            // versetzt sein. static: der Puffer muss bis zum Ende der Datenphase leben.
            static uint32_t status[4];
            status[0] = last_prozent;
            status[1] = verloren;
            status[2] = ring_verworfen;
            status[3] = ring_knapp;
            return tud_control_xfer(rhport, req, status, sizeof status);
        }
        default:
            return false;
    }
}

// streamen wird nur durch STOP gelöscht (und gesetzt durch START). Abziehen, Bus-Reset und
// Suspend ändern es nicht: Auf dem RP2040/RP2350-Treiber meldet TinyUSB "abgesteckt" nie, ein
// Bus-Reset ruft keinen Umount-Rückruf, und tud_umount_cb kommt nur bei SET_CONFIGURATION 0,
// das Android nicht schickt. So läuft der Strom nach einem Suspend (Kontaktwackler,
// Systemschlaf) oder Reset von selbst weiter, ohne dass die App START wiederholen muss;
// bloecke_senden schützt dabei vor dem geschlossenen Endpunkt, sobald tud_task() einen Reset
// abgearbeitet hat (kleines Zeitfenster davor, siehe dort).
void tud_umount_cb(void) {
    streamen = false;  // nur bei SET_CONFIGURATION 0; ein neues START setzt es wieder
}

void tud_suspend_cb(bool remote_wakeup_en) {
    (void)remote_wakeup_en;
    // streamen bleibt: nach dem Aufwachen läuft der Strom weiter
}

int main(void) {
    // 153,6 MHz liegen über den 150 MHz, die bei 1,10 V (Voreinstellung) zugesichert sind
    vreg_set_voltage(VREG_VOLTAGE_1_15);
    sleep_ms(10);  // Spannung einschwingen lassen, bevor der Takt steigt
    set_sys_clock_khz(SYS_KHZ, true);
    stdio_init_all();  // UART0 auf GP0/GP1 für Meldungen (Debug-Probe)

    gpio_init(PICO_DEFAULT_LED_PIN);
    gpio_set_dir(PICO_DEFAULT_LED_PIN, GPIO_OUT);

    printf("\nEchoHoot, sys %lu Hz, USB-Transferpuffer %d Byte\n", (unsigned long)clock_get_hz(clk_sys),
           (int)CFG_TUD_VENDOR_EPSIZE);

    tusb_init();
    multicore_launch_core1(kern1);

    uint64_t naechste = time_us_64();
    uint64_t naechste_meldung = naechste + 1000000;
    while (true) {
        tud_task();
        bloecke_senden();

        // Anzeige: nur "sendet", wenn START da ist UND der Endpunkt offen und nicht suspendiert
        // (der Datenstrom selbst hängt nur an streamen; Durchsicht 2, usb-P3)
        bool sendet = streamen && tud_vendor_mounted() && !tud_suspended();
        uint64_t jetzt = time_us_64();
        if (jetzt >= naechste) {
            naechste = jetzt + (sendet ? 100000 : 500000);
            gpio_xor_mask(1u << PICO_DEFAULT_LED_PIN);
        }
        if (jetzt >= naechste_meldung) {
            // jede Sekunde: Last = Anteil der Echtzeit, den Kern 1 für Lesen und Filtern braucht
            // (muss deutlich unter 100 % bleiben); Überlauf = Ring/Schlange, Daten verworfen
            naechste_meldung = jetzt + 1000000;
            printf("Last %lu %%, Schlange verloren %lu, Ring verworfen %lu, Ring knapp %lu, %s\n",
                   (unsigned long)last_prozent, (unsigned long)verloren,
                   (unsigned long)ring_verworfen, (unsigned long)ring_knapp,
                   sendet ? "sendet" : "wartet");
        }
    }
}
