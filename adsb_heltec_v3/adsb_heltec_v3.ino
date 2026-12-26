#include <Arduino.h>
#include "board_heltec_v3.h"

extern "C" {
void adsb_app_start(void);
int console_read_byte(void);
uint16_t battery_read_mv(void);
uint8_t battery_percent(uint16_t mv);
}

int console_read_byte(void) {
    return Serial.available() > 0 ? Serial.read() : -1;
}

uint16_t battery_read_mv(void) {
    static bool initialized = false;
    static bool active_high = true;

    if (!initialized) {
        pinMode(ADC_CTRL_PIN, OUTPUT);
        pinMode(VBAT_ADC_PIN, INPUT);
        analogSetPinAttenuation(VBAT_ADC_PIN, ADC_2_5db);

        digitalWrite(ADC_CTRL_PIN, HIGH);
        delay(5);
        uint32_t hi = analogReadMilliVolts(VBAT_ADC_PIN);

        digitalWrite(ADC_CTRL_PIN, LOW);
        delay(5);
        uint32_t lo = analogReadMilliVolts(VBAT_ADC_PIN);

        active_high = (hi >= lo);
        initialized = true;
    }

    digitalWrite(ADC_CTRL_PIN, active_high ? HIGH : LOW);
    delay(5);
    uint32_t sum = 0;
    for (int i = 0; i < 8; i++) {
        sum += analogReadMilliVolts(VBAT_ADC_PIN);
    }
    digitalWrite(ADC_CTRL_PIN, active_high ? LOW : HIGH);

    uint32_t avg_mv = (sum + 4) / 8;
    return (uint16_t)((avg_mv * 490UL + 50UL) / 100UL);
}

uint8_t battery_percent(uint16_t mv) {
    static const struct { uint16_t mv; uint8_t pct; } lut[] = {
        {4200, 100}, {4150, 95}, {4110, 90}, {4080, 85}, {4020, 80},
        {3980,  75}, {3950, 70}, {3910, 65}, {3870, 60}, {3850, 55},
        {3840,  50}, {3820, 45}, {3800, 40}, {3790, 35}, {3770, 30},
        {3750,  25}, {3730, 20}, {3710, 15}, {3690, 10}, {3610,  5},
        {3300,   0}
    };
    if (mv >= lut[0].mv) return 100;
    const size_t n = sizeof(lut) / sizeof(lut[0]);
    if (mv <= lut[n - 1].mv) return 0;
    for (size_t i = 0; i + 1 < n; i++) {
        if (mv >= lut[i + 1].mv) {
            uint16_t span_mv = lut[i].mv - lut[i + 1].mv;
            uint8_t span_pct = lut[i].pct - lut[i + 1].pct;
            return (uint8_t)(lut[i + 1].pct + ((uint32_t)(mv - lut[i + 1].mv) * span_pct + span_mv / 2) / span_mv);
        }
    }
    return 0;
}

void setup() {
    Serial.begin(115200);
    delay(100);
    adsb_app_start();
}

void loop() {
    vTaskDelete(NULL);
}
