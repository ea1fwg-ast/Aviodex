#ifndef ADSB_BOARD_HELTEC_V3_H
#define ADSB_BOARD_HELTEC_V3_H

/* Heltec WiFi LoRa 32 V3 (ESP32-S3FN8, 8 MB Flash, no PSRAM) */
enum {
    RADIO_CS    = 8,
    RADIO_CLK   = 9,
    RADIO_MOSI  = 10,
    RADIO_MISO  = 11,
    RADIO_RESET = 12,
    RADIO_BUSY  = 13,
    RADIO_DIO1  = 14,
    RADIO_TCXO  = 2,   /* DIO3 TCXO 1.8 V */

    OLED_SDA    = 17,
    OLED_SCL    = 18,
    OLED_RESET  = 21,
    VEXT_PIN    = 36,  /* Active-LOW 3.3V switched rail for OLED */

    BOOT_BUTTON = 0,   /* PRG / BOOT button */
    LED_PIN     = 35,
    VBAT_ADC_PIN = 1,  /* ADC1_CH0 battery voltage divider (390k / 100k) */
    ADC_CTRL_PIN = 37, /* Enables battery voltage divider */

    QUEUE_DEPTH = 32   /* Sized for internal SRAM without PSRAM */
};

#ifndef MAX_PENDING
#define MAX_PENDING 12
#endif

#endif
