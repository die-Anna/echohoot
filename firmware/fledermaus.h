#pragma once

// doku/usb-protokoll.md
#define FM_VENDOR_ID 0x2E8A
#define FM_PRODUCT_ID 0x4642
#define FM_KLASSE 0xFF
#define FM_UNTERKLASSE 0x42
#define FM_PROTOKOLL 0x01

#define FM_REQ_START 0x01
#define FM_REQ_STOP 0x02
#define FM_REQ_INFO 0x03
// Zähler der Sekundenzeile: 4 × uint32 LE (Last in %, Schlange verloren, Ring verworfen, Ring knapp)
#define FM_REQ_STATUS 0x04
// Microsoft OS 2.0 (WinUSB), wIndex 7; frei gewählter Code
#define FM_REQ_MICROSOFT 0x20

#define FM_BLOCK_BYTES 512
#define FM_KOPF_BYTES 8
#define FM_WERTE_JE_BLOCK 252
#define FM_KENNUNG 0xB47F
#define FM_FLAG_UEBERLAUF 0x0001

#define FM_ABTASTRATE 192000
#define FM_PDM_TAKT 3072000

#include <stdint.h>
// usb_descriptors.c: Microsoft-OS-2.0-Beschreibung für WinUSB
uint8_t const *fm_ms_os_20(uint16_t *laenge);

// Pins am Pico 2
#define PIN_MIC_CLOCK 2
#define PIN_MIC_DATA 3
