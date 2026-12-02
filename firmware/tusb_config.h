#pragma once

#define CFG_TUD_ENABLED 1
#define CFG_TUSB_RHPORT0_MODE OPT_MODE_DEVICE
#define CFG_TUD_ENDPOINT0_SIZE 64

#define CFG_TUD_CDC 0
#define CFG_TUD_MSC 0
#define CFG_TUD_HID 0
#define CFG_TUD_MIDI 0
#define CFG_TUD_VENDOR 1

// Platz für 8 Blöcke à 512 Byte
#define CFG_TUD_VENDOR_TX_BUFSIZE 4096
#define CFG_TUD_VENDOR_RX_BUFSIZE 64

// Größe des Transferpuffers des Vendor-Treibers (nicht wMaxPacketSize, der Deskriptor bleibt bei 64):
// So viele Bytes gibt der Treiber mit einem Transfer ab; die 64-Byte-Pakete setzt der USB-Treiber des
// RP2350 dann selbst im Interrupt fort. Gewählt wird der Wert je Bau in der CMakeLists.txt
// (fledermaus_ep512 = Hauptfassung, fledermaus_ep64 = Reserve, entspricht dem Verhalten von TinyUSB ohne Angabe).
#ifndef FM_VENDOR_EPSIZE
#define FM_VENDOR_EPSIZE 512
#endif
#define CFG_TUD_VENDOR_EPSIZE FM_VENDOR_EPSIZE
