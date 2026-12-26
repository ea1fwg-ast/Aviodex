#ifndef ADSB_BLE_AVIODEX_H
#define ADSB_BLE_AVIODEX_H

#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

bool ble_aviodex_init(void);
void ble_aviodex_deinit(void);
bool ble_aviodex_ready(void);
bool ble_aviodex_connected(void);
uint32_t ble_aviodex_passkey(void);
void ble_aviodex_notify_json(const char *json);
bool ble_aviodex_poll_sync_request(void);

#ifdef __cplusplus
}
#endif

#endif
