#include "aviodex.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static const char *DEX_PATH = "/log/dex.csv";
static DexEntry entries[AVIODEX_MAX];
static unsigned entry_count;
static bool dex_ready;

const char *aviodex_country(uint32_t icao) {
    static const struct { uint32_t lo, hi; const char *cc; } ranges[] = {
        {0x340000, 0x37FFFF, "ES"}, {0x380000, 0x3BFFFF, "FR"},
        {0x3C0000, 0x3FFFFF, "DE"}, {0x400000, 0x43FFFF, "GB"},
        {0x300000, 0x33FFFF, "IT"}, {0x490000, 0x497FFF, "PT"},
        {0x480000, 0x487FFF, "NL"}, {0x448000, 0x44FFFF, "BE"},
        {0x4B0000, 0x4B7FFF, "CH"}, {0x440000, 0x447FFF, "AT"},
        {0x4CA000, 0x4CFFFF, "IE"}, {0x488000, 0x48FFFF, "PL"},
        {0x4A8000, 0x4AFFFF, "SE"}, {0x478000, 0x47FFFF, "NO"},
        {0x458000, 0x45FFFF, "DK"}, {0x460000, 0x467FFF, "FI"},
        {0x468000, 0x46FFFF, "GR"}, {0x4B8000, 0x4BFFFF, "TR"},
        {0x470000, 0x477FFF, "HU"}, {0x498000, 0x49FFFF, "CZ"},
        {0x4A0000, 0x4A7FFF, "RO"}, {0x500000, 0x5003FF, "IL"},
        {0x020000, 0x027FFF, "MA"}, {0x06A000, 0x06AFFF, "QA"},
        {0x896000, 0x896FFF, "AE"}, {0x710000, 0x717FFF, "SA"},
        {0xA00000, 0xAFFFFF, "US"}, {0xC00000, 0xC3FFFF, "CA"},
        {0xE40000, 0xE7FFFF, "BR"}, {0x0D0000, 0x0D7FFF, "MX"},
        {0x7C0000, 0x7FFFFF, "AU"}, {0x840000, 0x87FFFF, "JP"}
    };
    for (size_t i = 0; i < sizeof(ranges) / sizeof(ranges[0]); i++) {
        if (icao >= ranges[i].lo && icao <= ranges[i].hi) return ranges[i].cc;
    }
    return "--";
}

static int find_icao(uint32_t icao) {
    for (unsigned i = 0; i < entry_count; i++) {
        if (entries[i].icao == icao) return (int)i;
    }
    return -1;
}

static void save_all(void) {
    if (!dex_ready) return;
    FILE *f = fopen(DEX_PATH, "w");
    if (!f) return;
    for (unsigned i = 0; i < entry_count; i++) {
        const DexEntry *e = &entries[i];
        fprintf(f, "%06X,%s,%u,%ld,%d\n",
                (unsigned)e->icao,
                e->callsign[0] ? e->callsign : "-",
                (unsigned)e->seen_count,
                (long)e->last_alt,
                e->has_alt ? 1 : 0);
    }
    fclose(f);
}

void aviodex_init(void) {
    entry_count = 0;
    dex_ready = true;
    FILE *f = fopen(DEX_PATH, "r");
    if (!f) return;
    char line[96];
    while (fgets(line, sizeof(line), f) && entry_count < AVIODEX_MAX) {
        unsigned icao = 0, cnt = 1;
        char cs[16] = {0};
        long alt = 0;
        int has_alt = 0;
        if (sscanf(line, "%x,%15[^,],%u,%ld,%d", &icao, cs, &cnt, &alt, &has_alt) >= 3 && icao != 0) {
            int idx = find_icao(icao);
            if (idx < 0) idx = (int)entry_count++;
            DexEntry *e = &entries[idx];
            e->icao = icao;
            if (strcmp(cs, "-") != 0) {
                strncpy(e->callsign, cs, sizeof(e->callsign) - 1);
                e->callsign[sizeof(e->callsign) - 1] = 0;
            } else {
                e->callsign[0] = 0;
            }
            e->seen_count = (uint16_t)(cnt > 65535 ? 65535 : cnt);
            e->last_alt = (int32_t)alt;
            e->has_alt = (has_alt != 0);
        }
    }
    fclose(f);
}

bool aviodex_record(uint32_t icao, const char *callsign, bool has_alt, int32_t alt_ft) {
    if (!icao) return false;
    int idx = find_icao(icao);
    bool is_new = (idx < 0);
    if (is_new) {
        if (entry_count < AVIODEX_MAX) {
            idx = (int)entry_count++;
        } else {
            idx = 0; /* Replace oldest slot if full */
        }
        memset(&entries[idx], 0, sizeof(DexEntry));
        entries[idx].icao = icao;
    }
    DexEntry *e = &entries[idx];
    if (e->seen_count < 65535) e->seen_count++;
    if (callsign && callsign[0]) {
        strncpy(e->callsign, callsign, sizeof(e->callsign) - 1);
        e->callsign[sizeof(e->callsign) - 1] = 0;
    }
    if (has_alt) {
        e->last_alt = alt_ft;
        e->has_alt = true;
    }
    if (is_new || (e->seen_count % 5 == 0)) {
        save_all();
    }
    return is_new;
}

unsigned aviodex_count(void) {
    return entry_count;
}

void aviodex_for_each(void (*cb)(const DexEntry *e)) {
    if (!cb) return;
    for (unsigned i = 0; i < entry_count; i++) {
        cb(&entries[i]);
    }
}
