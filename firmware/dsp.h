// PDM -> PCM: 3,072 MHz Bitstrom auf 192 kHz int16
#pragma once
#include <stdint.h>

// Filter berechnen, Zustand zurücksetzen
void dsp_init(void);

// n PDM-Bytes verarbeiten (früheste zuerst, MSB = frühestes Bit).
// Schreibt n/2 Werte nach out und gibt deren Anzahl zurück. n muss gerade sein.
int dsp_verarbeiten(const uint8_t *pdm, int n, int16_t *out);
