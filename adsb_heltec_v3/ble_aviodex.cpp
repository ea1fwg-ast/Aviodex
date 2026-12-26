#include "ble_aviodex.h"
#include <NimBLEDevice.h>
#include "esp_random.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs.h"
#include <atomic>
#include <string.h>

static const char *SVC_UUID = "6e400001-b5a3-f393-e0a9-e50e24dcca9e";
static const char *RX_UUID  = "6e400002-b5a3-f393-e0a9-e50e24dcca9e";
static const char *TX_UUID  = "6e400003-b5a3-f393-e0a9-e50e24dcca9e";

static NimBLEServer *pServer = nullptr;
static NimBLECharacteristic *pTxChar = nullptr;
static std::atomic<bool> ble_ready{false};
static std::atomic<bool> ble_connected{false};
static std::atomic<bool> ble_subscribed{false};
static std::atomic<bool> sync_requested{false};
static std::atomic<uint16_t> peer_mtu{23};
static uint32_t device_passkey = 0;

static uint32_t load_or_create_passkey(void) {
    nvs_handle_t h;
    uint32_t pin = 0;
    if (nvs_open("adsb", NVS_READWRITE, &h) == ESP_OK) {
        if (nvs_get_u32(h, "ble_pin", &pin) != ESP_OK || pin < 100000 || pin > 999999) {
            pin = 100000 + (esp_random() % 900000);
            nvs_set_u32(h, "ble_pin", pin);
            nvs_commit(h);
        }
        nvs_close(h);
    } else {
        pin = 100000 + (esp_random() % 900000);
    }
    return pin;
}

class ServerCallbacks : public NimBLEServerCallbacks {
    void onConnect(NimBLEServer *server, NimBLEConnInfo &connInfo) override {
        ble_connected.store(true);
        ble_subscribed.store(false);
        uint16_t mtu = server->getPeerMTU(connInfo.getConnHandle());
        peer_mtu.store(mtu >= 23 ? mtu : 23);
        if (!connInfo.isEncrypted()) {
            NimBLEDevice::startSecurity(connInfo.getConnHandle());
        }
    }
    void onMTUChange(uint16_t MTU, NimBLEConnInfo &connInfo) override {
        (void)connInfo;
        peer_mtu.store(MTU >= 23 ? MTU : 23);
    }
    void onDisconnect(NimBLEServer *server, NimBLEConnInfo &connInfo, int reason) override {
        (void)server;
        (void)connInfo;
        (void)reason;
        ble_connected.store(false);
        ble_subscribed.store(false);
        peer_mtu.store(23);
        if (ble_ready.load()) {
            NimBLEDevice::startAdvertising();
        }
    }
};

class TxCallbacks : public NimBLECharacteristicCallbacks {
    void onSubscribe(NimBLECharacteristic *pChar, NimBLEConnInfo &connInfo, uint16_t subValue) override {
        (void)pChar;
        (void)connInfo;
        bool sub = (subValue != 0);
        ble_subscribed.store(sub);
        if (sub) {
            sync_requested.store(true);
        }
    }
};

class RxCallbacks : public NimBLECharacteristicCallbacks {
    void onWrite(NimBLECharacteristic *pChar, NimBLEConnInfo &connInfo) override {
        (void)connInfo;
        std::string val = pChar->getValue();
        if (val == "SYNC" || val == "SYNC\n") {
            sync_requested.store(true);
        }
    }
};

static ServerCallbacks serverCb;
static TxCallbacks txCb;
static RxCallbacks rxCb;

bool ble_aviodex_init(void) {
    if (ble_ready.load()) return true;
    device_passkey = load_or_create_passkey();

    if (!NimBLEDevice::init("AvioDex-V3")) {
        return false;
    }
    NimBLEDevice::setMTU(247);
    NimBLEDevice::setSecurityAuth(true, true, true); /* Bonding + MITM + LE Secure Connections */
    NimBLEDevice::setSecurityIOCap(BLE_HS_IO_DISPLAY_ONLY);
    NimBLEDevice::setSecurityPasskey(device_passkey);

    pServer = NimBLEDevice::createServer();
    if (!pServer) return false;
    pServer->setCallbacks(&serverCb);

    NimBLEService *pService = pServer->createService(SVC_UUID);
    if (!pService) return false;

    pTxChar = pService->createCharacteristic(
        TX_UUID,
        NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::READ_ENC | NIMBLE_PROPERTY::READ_AUTHEN | NIMBLE_PROPERTY::NOTIFY
    );
    NimBLECharacteristic *pRxChar = pService->createCharacteristic(
        RX_UUID,
        NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_ENC | NIMBLE_PROPERTY::WRITE_AUTHEN
    );
    if (!pTxChar || !pRxChar) return false;
    pTxChar->setCallbacks(&txCb);
    pRxChar->setCallbacks(&rxCb);

    if (!pService->start()) return false;

    NimBLEAdvertising *pAdv = NimBLEDevice::getAdvertising();
    pAdv->addServiceUUID(SVC_UUID);
    pAdv->setName("AvioDex-V3");
    pAdv->enableScanResponse(true);
    if (!pAdv->start()) return false;

    ble_ready.store(true);
    return true;
}

void ble_aviodex_deinit(void) {
    if (!ble_ready.load()) return;
    ble_ready.store(false);
    ble_connected.store(false);
    ble_subscribed.store(false);
    NimBLEDevice::deinit(false);
}

bool ble_aviodex_ready(void) {
    return ble_ready.load();
}

bool ble_aviodex_connected(void) {
    return ble_connected.load();
}

uint32_t ble_aviodex_passkey(void) {
    return device_passkey;
}

void ble_aviodex_notify_json(const char *json) {
    if (!ble_ready.load() || !ble_connected.load() || !ble_subscribed.load() || !pTxChar || !json) return;
    size_t len = strlen(json);
    if (len == 0 || len > 240) return;

    uint8_t line[244];
    memcpy(line, json, len);
    line[len++] = '\n';

    uint16_t mtu = peer_mtu.load();
    size_t chunk = mtu > 23 ? (size_t)(mtu - 3) : 20;
    if (chunk > 240) chunk = 240;

    for (size_t off = 0; off < len; off += chunk) {
        size_t n = len - off;
        if (n > chunk) n = chunk;
        pTxChar->setValue(line + off, n);
        pTxChar->notify();
        if (off + n < len) {
            vTaskDelay(pdMS_TO_TICKS(5));
        }
    }
}

bool ble_aviodex_poll_sync_request(void) {
    return sync_requested.exchange(false);
}
