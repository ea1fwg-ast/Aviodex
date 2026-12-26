#ifndef ADSB_AVIODEX_H
#define ADSB_AVIODEX_H

#include <stdbool.h>
#include <stdint.h>

enum { AVIODEX_MAX = 256 };

typedef struct {
    uint32_t icao;
    char callsign[9];
    uint16_t seen_count;
    int32_t last_alt;
    bool has_alt;
} DexEntry;

void aviodex_init(void);
bool aviodex_record(uint32_t icao, const char *callsign, bool has_alt, int32_t alt_ft);
unsigned aviodex_count(void);
void aviodex_for_each(void (*cb)(const DexEntry *e));
const char *aviodex_country(uint32_t icao);

#endif
