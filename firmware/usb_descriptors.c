// USB-Beschreibung laut doku/usb-protokoll.md
#include "tusb.h"
#include "pico/unique_id.h"
#include "fledermaus.h"

static tusb_desc_device_t const geraet = {
    .bLength = sizeof(tusb_desc_device_t),
    .bDescriptorType = TUSB_DESC_DEVICE,
    .bcdUSB = 0x0210,  // ≥ 2.01, sonst fragt Windows nicht nach dem BOS
    .bDeviceClass = 0x00,
    .bDeviceSubClass = 0x00,
    .bDeviceProtocol = 0x00,
    .bMaxPacketSize0 = CFG_TUD_ENDPOINT0_SIZE,
    .idVendor = FM_VENDOR_ID,
    .idProduct = FM_PRODUCT_ID,
    .bcdDevice = 0x0100,
    .iManufacturer = 1,
    .iProduct = 2,
    .iSerialNumber = 3,
    .bNumConfigurations = 1,
};

uint8_t const *tud_descriptor_device_cb(void) {
    return (uint8_t const *)&geraet;
}

// ---- WinUSB: Windows bindet den Treiber dann von selbst, ohne Zadig/INF ----
// Microsoft OS 2.0: das BOS verweist auf einen Vendor-Request, der die
// Kennung „WINUSB“ und eine DeviceInterfaceGUID liefert. Nicht zusammengesetztes
// Gerät, daher ohne Configuration-/Function-Subset.

#define MS_OS_20_LAENGE (10 + 20 + 132)
#define BOS_LAENGE (TUD_BOS_DESC_LEN + TUD_BOS_MICROSOFT_OS_DESC_LEN)

static uint8_t const bos[] = {
    TUD_BOS_DESCRIPTOR(BOS_LAENGE, 1),
    TUD_BOS_MS_OS_20_DESCRIPTOR(MS_OS_20_LAENGE, FM_REQ_MICROSOFT),
};

uint8_t const *tud_descriptor_bos_cb(void) {
    return bos;
}

static uint8_t const ms_os_20[] = {
    // Kopf: Länge, Typ, Windows-Version (8.1+), Gesamtlänge
    U16_TO_U8S_LE(10), U16_TO_U8S_LE(MS_OS_20_SET_HEADER_DESCRIPTOR),
    U32_TO_U8S_LE(0x06030000), U16_TO_U8S_LE(MS_OS_20_LAENGE),
    // Compatible ID „WINUSB“
    U16_TO_U8S_LE(20), U16_TO_U8S_LE(MS_OS_20_FEATURE_COMPATBLE_ID),
    'W', 'I', 'N', 'U', 'S', 'B', 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
    // Registry: DeviceInterfaceGUIDs (REG_MULTI_SZ), damit libusb das Gerät findet
    U16_TO_U8S_LE(132), U16_TO_U8S_LE(MS_OS_20_FEATURE_REG_PROPERTY),
    U16_TO_U8S_LE(0x0007), U16_TO_U8S_LE(42),
    'D', 0, 'e', 0, 'v', 0, 'i', 0, 'c', 0, 'e', 0, 'I', 0, 'n', 0, 't', 0, 'e', 0, 'r', 0,
    'f', 0, 'a', 0, 'c', 0, 'e', 0, 'G', 0, 'U', 0, 'I', 0, 'D', 0, 's', 0, 0, 0,
    U16_TO_U8S_LE(80),
    '{', 0, '7', 0, 'B', 0, '3', 0, 'E', 0, '1', 0, 'F', 0, '2', 0, 'A', 0, '-', 0,
    '4', 0, 'C', 0, '6', 0, 'D', 0, '-', 0, '4', 0, '8', 0, 'B', 0, '9', 0, '-', 0,
    '9', 0, 'E', 0, '2', 0, 'F', 0, '-', 0, '5', 0, 'A', 0, '1', 0, 'C', 0, '7', 0,
    'D', 0, '3', 0, 'E', 0, '8', 0, 'B', 0, '4', 0, '0', 0, '}', 0, 0, 0, 0, 0,
};

_Static_assert(sizeof ms_os_20 == MS_OS_20_LAENGE, "MS-OS-2.0-Länge stimmt nicht");

uint8_t const *fm_ms_os_20(uint16_t *laenge) {
    *laenge = sizeof ms_os_20;
    return ms_os_20;
}

#define EP_AUS 0x01
#define EP_EIN 0x81
#define KONFIG_LAENGE (TUD_CONFIG_DESC_LEN + 9 + 7 + 7)

static uint8_t const konfiguration[] = {
    TUD_CONFIG_DESCRIPTOR(1, 1, 0, KONFIG_LAENGE, 0x00, 100),
    // Schnittstelle 0: herstellerspezifisch, 2 Endpunkte (OUT bleibt ungenutzt,
    // TinyUSB braucht das Paar)
    9, TUSB_DESC_INTERFACE, 0, 0, 2, FM_KLASSE, FM_UNTERKLASSE, FM_PROTOKOLL, 4,
    7, TUSB_DESC_ENDPOINT, EP_AUS, TUSB_XFER_BULK, U16_TO_U8S_LE(64), 0,
    7, TUSB_DESC_ENDPOINT, EP_EIN, TUSB_XFER_BULK, U16_TO_U8S_LE(64), 0,
};

uint8_t const *tud_descriptor_configuration_cb(uint8_t index) {
    (void)index;
    return konfiguration;
}

static char const *const texte[] = {
    NULL,                    // 0: Sprache, eigens behandelt
    "Eigenbau",              // 1
    "EchoHoot",              // 2
    NULL,                    // 3: Seriennummer aus der Flash-ID
    "Ultraschall-Mikrofon",  // 4
};

static uint16_t puffer[33];

uint16_t const *tud_descriptor_string_cb(uint8_t index, uint16_t langid) {
    (void)langid;
    int n;
    if (index == 0) {
        puffer[1] = 0x0409;
        n = 1;
    } else {
        char seriennr[2 * PICO_UNIQUE_BOARD_ID_SIZE_BYTES + 1];
        char const *s;
        if (index == 3) {
            pico_get_unique_board_id_string(seriennr, sizeof seriennr);
            s = seriennr;
        } else if (index < sizeof texte / sizeof texte[0]) {
            s = texte[index];
        } else {
            return NULL;
        }
        for (n = 0; s[n] && n < 32; n++) puffer[1 + n] = (uint8_t)s[n];
    }
    puffer[0] = (uint16_t)((TUSB_DESC_STRING << 8) | (2 * n + 2));
    return puffer;
}
