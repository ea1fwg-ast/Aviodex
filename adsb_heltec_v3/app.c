/* Heltec WiFi LoRa 32 V3 / SX1262 passive Mode S receiver.
 *
 * Core 0 owns the radio. It polls for a finished capture, copies it, and
 * rearms. Core 1 runs the decoder. Neither side shares a mutable waveform:
 * FreeRTOS copies each Capture into the queue. The third, low-priority task
 * owns the screen, button, flash and Serial console. */
#include "board_heltec_v3.h"
#include "aviodex.h"
#include "ble_aviodex.h"
#include "cpr.h"
#include "receiver.h"
#include <math.h>
#include "radio.h"
#include "display.h"
#include "storage.h"
#include "tuning.h"
#include "nvs.h"
#include "nvs_flash.h"
#include "driver/gpio.h"
#include "driver/rtc_io.h"
#include "esp_random.h"
#include "esp_sleep.h"
#include "esp_timer.h"
#include "freertos/FreeRTOS.h"
#include "freertos/queue.h"
#include "freertos/task.h"
#include <inttypes.h>
#include <stdatomic.h>
#include <stdio.h>
#include <string.h>

extern int console_read_byte(void);
extern uint16_t battery_read_mv(void);
extern uint8_t battery_percent(uint16_t mv);

enum { UNCHECKED=8, SCREEN_SLEEP_MS=30000 };
/* Advances only when both the fresh queue and the deferred passes are idle. */
static atomic_uint idle_polls;
static QueueHandle_t captures, results;
static uint32_t boot_id;
static atomic_uint bursts, polls, restarts, full_queue, high_water, max_rearm_us, deferred, filtered;
static atomic_bool ready, sleep_requested, radio_asleep;
static int64_t now_ms(void) { return esp_timer_get_time()/1000; }

static void wake_radio(void *task) { xTaskNotifyGive((TaskHandle_t)task); }

/* Frequency changes cross the cores as requests. Only the radio task touches
 * the synthesizer. "Applied" means calibration and rearming both succeeded. */
static atomic_uint requested_hz=DEFAULT_HZ, applied_hz, failed_hz;
static atomic_bool watching;
static Menu menu;
static uint32_t saved_hz=DEFAULT_HZ;
static bool settings_ok;
static Scope scope;
static ScopeView view;
static portMUX_TYPE scope_lock=portMUX_INITIALIZER_UNLOCKED;
static uint16_t bat_mv;
static uint8_t bat_pct;
static bool screen_sleeping;
static int64_t last_activity_ms;
static uint32_t emergency_icao;
static char emergency_sq[5];
static int64_t emergency_ms;
static int led_pulses_left;
static bool led_on;
static int64_t led_next_ms;

static void led_trigger(int pulses) {
    if (pulses > led_pulses_left) led_pulses_left = pulses;
}

static void led_tick(int64_t now) {
    if (now < led_next_ms) return;
    if (led_on) {
        gpio_set_level((gpio_num_t)LED_PIN, 0);
        led_on = false;
        led_next_ms = now + 80;
    } else if (led_pulses_left > 0) {
        gpio_set_level((gpio_num_t)LED_PIN, 1);
        led_on = true;
        led_pulses_left--;
        led_next_ms = now + 70;
    }
}

typedef struct {
    uint32_t icao;
    CprTrack cpr;
    int gs_kt, trk_deg;
    bool has_vel;
    int vr_fpm;
    bool has_vr;
    char squawk[5];
    int emg;
    bool has_status;
    int64_t last_ms;
} LiveTrack;

static LiveTrack tracks[16];

static void decode_squawk_13(uint16_t id13, char out[5]) {
    int a = ((id13 >> 7) & 1) * 4 + ((id13 >> 9) & 1) * 2 + ((id13 >> 11) & 1);
    int b = ((id13 >> 1) & 1) * 4 + ((id13 >> 3) & 1) * 2 + ((id13 >> 5) & 1);
    int c = ((id13 >> 8) & 1) * 4 + ((id13 >> 10) & 1) * 2 + ((id13 >> 12) & 1);
    int d = ((id13 >> 0) & 1) * 4 + ((id13 >> 2) & 1) * 2 + ((id13 >> 4) & 1);
    snprintf(out, 5, "%d%d%d%d", a, b, c, d);
}

static bool is_emergency_track(const LiveTrack *lt) {
    if (!lt || !lt->has_status) return false;
    return lt->emg == 1 || lt->emg == 4 || lt->emg == 5 ||
           !strcmp(lt->squawk, "7700") ||
           !strcmp(lt->squawk, "7600") ||
           !strcmp(lt->squawk, "7500");
}

static const LiveTrack *live_track_update(uint32_t icao, const uint8_t *w, unsigned len, int64_t now) {
    if (!icao) return NULL;
    int slot = -1, oldest = 0;
    for (int i = 0; i < 16; i++) {
        if (tracks[i].icao == icao) { slot = i; break; }
        if (tracks[i].last_ms < tracks[oldest].last_ms) oldest = i;
    }
    if (slot < 0) {
        slot = oldest;
        memset(&tracks[slot], 0, sizeof(LiveTrack));
        tracks[slot].icao = icao;
    }
    LiveTrack *t = &tracks[slot];
    t->last_ms = now;
    if (len == 14 && (w[0] >> 3) == 17) {
        cpr_update(&t->cpr, w, now);
        int tc = w[4] >> 3;
        if (tc == 19) {
            int sub = w[4] & 7;
            if (sub == 1 || sub == 2) {
                int scale = (sub == 2) ? 4 : 1;
                int ew = ((w[5] & 3) << 8) | w[6];
                int ns = ((w[7] & 127) << 3) | (w[8] >> 5);
                if (ew && ns) {
                    int east = (ew - 1) * scale * ((w[5] & 4) ? -1 : 1);
                    int north = (ns - 1) * scale * ((w[7] & 128) ? -1 : 1);
                    t->gs_kt = (int)lrint(hypot((double)east, (double)north));
                    if (east || north) {
                        t->trk_deg = ((int)lrint(atan2((double)east, (double)north) * 180.0 / 3.141592653589793) + 360) % 360;
                    }
                    t->has_vel = true;
                }
            }
            if (sub >= 1 && sub <= 4) {
                int climb = ((w[8] & 7) << 6) | (w[9] >> 2);
                if (climb) {
                    t->vr_fpm = (climb - 1) * 64 * ((w[8] & 8) ? -1 : 1);
                    t->has_vr = true;
                }
            }
        } else if (tc == 28 && (w[4] & 7) == 1) {
            int emg = (w[5] >> 5) & 7;
            uint16_t id13 = ((uint16_t)(w[5] & 0x1F) << 8) | w[6];
            t->emg = emg;
            t->has_status = true;
            if (id13 != 0) {
                decode_squawk_13(id13, t->squawk);
            } else if (emg == 1) {
                strcpy(t->squawk, "7700");
            } else if (emg == 4) {
                strcpy(t->squawk, "7600");
            } else if (emg == 5) {
                strcpy(t->squawk, "7500");
            }
        }
    }
    return t;
}

static void extract_adsb_fields(const uint8_t *w, unsigned len,
                                uint32_t *icao, char cs[9], bool *has_alt, int32_t *alt_ft) {
    *icao = ((uint32_t)w[1] << 16) | ((uint32_t)w[2] << 8) | w[3];
    cs[0] = 0;
    *has_alt = false;
    *alt_ft = 0;
    if (len != 14 || (w[0] >> 3) != 17) return;
    int tc = w[4] >> 3;
    if (tc >= 1 && tc <= 4) {
        uint64_t bits = 0;
        for (int i = 5; i <= 10; i++) bits = (bits << 8) | w[i];
        for (int i = 0; i < 8; i++) {
            int ch = (int)((bits >> (42 - 6 * i)) & 63);
            if (ch == 32) cs[i] = ' ';
            else if (ch >= 1 && ch <= 26) cs[i] = (char)('A' + ch - 1);
            else if (ch >= 48 && ch <= 57) cs[i] = (char)ch;
            else { cs[0] = 0; break; }
        }
        cs[8] = 0;
        for (int i = 7; i >= 0 && cs[i] == ' '; i--) cs[i] = 0;
    } else if ((tc >= 9 && tc <= 18)) {
        int code = (w[5] << 4) | (w[6] >> 4);
        if (code & 16) {
            *alt_ft = 25 * ((code >> 5) * 16 + (code & 15)) - 1000;
            *has_alt = true;
        }
    }
}

static void ble_send_dex_cb(const DexEntry *e) {
    char buf[160];
    snprintf(buf, sizeof(buf),
             "{\"t\":\"dex\",\"icao\":\"%06X\",\"cc\":\"%s\",\"cs\":\"%s\",\"cnt\":%u,\"alt\":%ld}",
             (unsigned)e->icao, aviodex_country(e->icao),
             e->callsign[0] ? e->callsign : "", (unsigned)e->seen_count,
             (long)(e->has_alt ? e->last_alt : 0));
    ble_aviodex_notify_json(buf);
    vTaskDelay(pdMS_TO_TICKS(15));
}

static void serial_print_dex_cb(const DexEntry *e) {
    printf("SXDEX %06X cc=%s cs=%s cnt=%u alt=%ld\n",
           (unsigned)e->icao, aviodex_country(e->icao),
           e->callsign[0] ? e->callsign : "-", (unsigned)e->seen_count,
           (long)(e->has_alt ? e->last_alt : 0));
}

static bool wake_screen(int64_t now) {
    last_activity_ms=now;
    if (!screen_sleeping) return false;
    screen_sleeping=false;
    display_wake();
    return true;
}

static void overlay_status(Screen s, CardView card, int64_t now) {
    char tag[8];
    snprintf(tag,sizeof(tag),"%u%%",bat_pct);
    size_t tlen=strlen(tag);
    /* Center the percentage in the blank space of the inverted top status bar. */
    size_t len=strlen(s[0]);
    size_t best_start=0, best_len=0, cur_start=0, cur_len=0;
    for (size_t i=0; i<=len; i++) {
        if (i<len && s[0][i]==' ') {
            if (!cur_len) cur_start=i;
            cur_len++;
        } else {
            if (cur_len>best_len) { best_start=cur_start; best_len=cur_len; }
            cur_len=0;
        }
    }
    if (best_len>=tlen+2) {
        size_t pos=best_start+(best_len-tlen)/2;
        memcpy(s[0]+pos,tag,tlen);
    }
    if (card==NO_CARD && ble_aviodex_ready() && !ble_aviodex_connected() && !s[4][0]) {
        snprintf(s[4],COLUMNS+1,"BLE PIN %06lu",(unsigned long)ble_aviodex_passkey());
    }
    if (emergency_icao != 0 && now - emergency_ms < 60000) {
        snprintf(s[7], COLUMNS + 1, "EMRG %s %06X", emergency_sq, (unsigned)emergency_icao);
    }
}

static void load_dial(void) {
    nvs_handle_t handle;
    settings_ok=nvs_flash_init()==ESP_OK;
    if (!settings_ok || nvs_open("adsb",NVS_READONLY,&handle)!=ESP_OK) return;
    uint32_t hz;
    if (nvs_get_u32(handle,"dial",&hz)==ESP_OK && hz>=MIN_HZ && hz<=MAX_HZ) saved_hz=hz;
    nvs_close(handle);
    atomic_store(&requested_hz,saved_hz);
}

static bool save_dial(uint32_t hz) {
    if (saved_hz==hz) return true;
    nvs_handle_t h;
    if (!settings_ok || nvs_open("adsb",NVS_READWRITE,&h)!=ESP_OK) return false;
    esp_err_t err=nvs_set_u32(h,"dial",hz);
    if (err==ESP_OK) err=nvs_commit(h);
    nvs_close(h);
    if (err==ESP_OK) saved_hz=hz;
    return err==ESP_OK;
}

static esp_err_t arm_channel(Capture *c) {
    uint32_t requested=atomic_load(&requested_hz);
    if (requested!=c->dial_hz) {
        esp_err_t err=radio_tune(requested);
        if (err==ESP_OK) c->dial_hz=requested;
        else {
            atomic_store(&failed_hz,requested);
            /* A rejected dial must not strand the receiver out of lock. */
            unsigned failed=requested;
            atomic_compare_exchange_strong(&requested_hz,&failed,c->dial_hz);
            err=radio_tune(c->dial_hz);
            if (err!=ESP_OK) return err;
        }
    }
    esp_err_t err=radio_calibrate(&c->floor,&c->threshold);
    if (err==ESP_OK) err=radio_arm(c->threshold);
    if (err==ESP_OK) atomic_store(&applied_hz,c->dial_hz);
    return err;
}

static esp_err_t sample_scope(uint32_t hz, int64_t now, const Capture *burst) {
    static int64_t last=-1;
    if (!atomic_load(&watching) || (now==last && !burst)) return ESP_OK;
    uint8_t code;
    esp_err_t err=radio_rssi(&code);
    if (err!=ESP_OK) return err;
    last=now;
    portENTER_CRITICAL(&scope_lock);
    scope_sample(&scope,hz,now,code,burst);
    portEXIT_CRITICAL(&scope_lock);
    return ESP_OK;
}

static esp_err_t listen(void) {
    Capture c={.dial_hz=DEFAULT_HZ};
    esp_err_t err=radio_start(false);
    if (err==ESP_OK) err=arm_channel(&c);
    if (err!=ESP_OK) return err;
    atomic_store(&ready,true);
    printf("SXREADY %08"PRIx32"\n",boot_id);
    fflush(stdout);
    int64_t last_armed=now_ms(), calibrated=last_armed;
    while (true) {
        ulTaskNotifyTake(pdTRUE,portMAX_DELAY);
        if (atomic_load(&sleep_requested)) return ESP_OK;
        uint8_t state;
        err=radio_state(&state);
        if (err!=ESP_OK) return err;
        atomic_fetch_add(&polls,1);
        int64_t now=now_ms(), detected=esp_timer_get_time();
        if (state==SCAN_COMPLETE) {
            c.first_ms=last_armed;
            c.last_ms=now;
            err=radio_read(c.raw);
            if (err!=ESP_OK) return err;
            c.block=atomic_fetch_add(&bursts,1)+1;
        } else if (state!=SCAN_ARMED) return ESP_ERR_INVALID_RESPONSE;

        err=sample_scope(c.dial_hz,now,state==SCAN_COMPLETE ? &c : NULL);
        if (err!=ESP_OK) return err;
        bool recalibrate=c.dial_hz!=atomic_load(&requested_hz) || now-calibrated>=60000;
        /* Start the next capture before spending time on this one. At a
         * frequency change preserve the old capture's dial and floor until
         * the queue has copied them. */
        if (state==SCAN_COMPLETE && !recalibrate) {
            if ((err=radio_arm(c.threshold))!=ESP_OK) return err;
        }
        int64_t rearmed=esp_timer_get_time();
        if (state==SCAN_COMPLETE) {
            unsigned waiting=uxQueueMessagesWaiting(captures);
            ReplyShape needed=waiting<QUEUE_DEPTH/2 ? SHORT_REPLY : LONG_REPLY;
            if (waiting>=UNCHECKED && decoder_candidate(&c)<needed) {
                atomic_fetch_add(&filtered,1);
            } else if (xQueueSend(captures,&c,0)!=pdTRUE) {
                atomic_fetch_add(&full_queue,1);
            } else {
                unsigned depth=uxQueueMessagesWaiting(captures);
                if (depth>atomic_load(&high_water)) atomic_store(&high_water,depth);
            }
        }
        if (recalibrate) {
            if (state==SCAN_ARMED && (err=radio_finish())!=ESP_OK) return err;
            err=arm_channel(&c);
            if (err!=ESP_OK) return err;
            rearmed=esp_timer_get_time();
            calibrated=rearmed/1000;
        }
        last_armed=rearmed/1000;
        if (state==SCAN_COMPLETE) {
            unsigned us=rearmed-detected;
            if (us>atomic_load(&max_rearm_us)) atomic_store(&max_rearm_us,us);
        }
    }
}

static void radio_task(void *unused) {
    ESP_ERROR_CHECK(radio_bus_init());
    esp_timer_handle_t timer;
    esp_timer_create_args_t args={.callback=wake_radio,.arg=xTaskGetCurrentTaskHandle(),
                                  .name="poll radio",.skip_unhandled_events=true};
    ESP_ERROR_CHECK(esp_timer_create(&args,&timer));
    ESP_ERROR_CHECK(esp_timer_start_periodic(timer,250));
    while (true) {
        if (atomic_load(&sleep_requested)) {
            esp_timer_stop(timer);
            radio_sleep();
            atomic_store(&ready,false);
            atomic_store(&radio_asleep,true);
            vTaskDelay(portMAX_DELAY);
        }
        esp_err_t err=radio_self_test();
        if (err==ESP_OK && !atomic_load(&sleep_requested)) err=listen();
        if (atomic_load(&sleep_requested)) continue;
        atomic_store(&ready,false);
        atomic_fetch_add(&restarts,1);
        printf("SXERROR radio %s\n",esp_err_to_name(err));
        vTaskDelay(pdMS_TO_TICKS(1000));
    }
}

/* A window of noise can wait for the next periodic trace. An accepted
 * aircraft word always goes through to the log and the display. */
static void report(const Result *r) {
    static int64_t last_report=-1000;
    int64_t now=now_ms();
    if (!r->length && !r->score && now-last_report<250) return;
    if (xQueueSend(results,r,r->length?portMAX_DELAY:0)==pdTRUE) last_report=now;
}

static void decode_task(void *unused) {
    Capture c;
    while (true) {
        if (xQueueReceive(captures,&c,0)) decoder_capture(&c);
        else if (!decoder_idle(now_ms())) {
            atomic_fetch_add(&idle_polls,1);
            if (xQueueReceive(captures,&c,pdMS_TO_TICKS(10))) decoder_capture(&c);
        }
        atomic_store(&deferred,decoder_evictions());
        vTaskDelay(1);  /* Let this core's idle task run even in dense traffic. */
    }
}

static const char *menu_message;
static bool save_pending, mounted, have_trace;
static unsigned test_count;
static int64_t cleared_through_ms=-1;

static void close_menu(void) {
    menu.open=false;
    save_pending=false;
    atomic_store(&watching,false);
}

static void finish_save(void) {
    if (!save_pending || !atomic_load(&ready) || menu.hz!=atomic_load(&applied_hz)) return;
    save_pending=false;
    if (save_dial(menu.hz)) close_menu();
    else menu_message="Save failed";
}

static void enter_deep_sleep(void) {
    atomic_store(&sleep_requested,true);
    for (int i=0; i<50 && !atomic_load(&radio_asleep); i++)
        vTaskDelay(pdMS_TO_TICKS(10));
    puts("SXSLEEP");
    fflush(stdout);
    vTaskDelay(pdMS_TO_TICKS(30));
    gpio_set_level((gpio_num_t)LED_PIN, 0);
    ble_aviodex_deinit();
    if (!screen_sleeping) display_sleep();
    gpio_hold_en((gpio_num_t)VEXT_PIN);
    gpio_deep_sleep_hold_en();
    while (!gpio_get_level(BOOT_BUTTON)) vTaskDelay(pdMS_TO_TICKS(20));
    vTaskDelay(pdMS_TO_TICKS(50));
    rtc_gpio_init((gpio_num_t)BOOT_BUTTON);
    rtc_gpio_set_direction((gpio_num_t)BOOT_BUTTON,RTC_GPIO_MODE_INPUT_ONLY);
    rtc_gpio_pullup_en((gpio_num_t)BOOT_BUTTON);
    rtc_gpio_pulldown_dis((gpio_num_t)BOOT_BUTTON);
    esp_sleep_enable_ext0_wakeup((gpio_num_t)BOOT_BUTTON,0);
    esp_deep_sleep_start();
}

static void handle_key(Key key) {
    if (key==KEY_NONE) return;
    bool woke=wake_screen(now_ms());
    if (woke && key==KEY_TAP) return;
    if (!menu.open) {
        if (key==KEY_TAP) history_older();
        if (key==KEY_HOLD) history_live();
        if (key==KEY_DOUBLE) {
            menu_open(&menu,atomic_load(&requested_hz),SLEEP_NOW);
            portENTER_CRITICAL(&scope_lock);
            memset(&scope,0,sizeof(scope));
            portEXIT_CRITICAL(&scope_lock);
            menu_message=NULL;
            atomic_store(&watching,true);
        }
        return;
    }
    if (key==KEY_REPEAT && menu.action!=TUNE_UP && menu.action!=TUNE_DOWN) return;
    menu_message=NULL;
    save_pending=false;
    if (key==KEY_DOUBLE) {
        save_pending=true;
        finish_save();
    } else if (key==KEY_TAP) menu_next(&menu);
    else if (key==KEY_HOLD || key==KEY_REPEAT) {
        if (menu.action==SLEEP_NOW) {
            if (key==KEY_HOLD) enter_deep_sleep();
        } else if (menu.action==DISCARD) {
            atomic_store(&requested_hz,saved_hz);
            close_menu();
        } else if (menu.action==CLEAR_HISTORY) {
            int64_t cutoff=now_ms();
            EraseResult result=mounted ? storage_clear_packets() : ERASE_FAILED;
            if (result==ERASE_FAILED) { menu_message="Erase failed"; return; }
            history_clear();
            cleared_through_ms=cutoff;
            test_count=0;
            have_trace=false;
            menu_message=result==ERASE_DONE ? "History cleared" : "Erase incomplete";
        } else {
            menu_adjust(&menu);
            atomic_store(&failed_hz,0);
            atomic_store(&requested_hz,menu.hz);
        }
    }
}

static void button(void) {
    static Button b;
    handle_key(button_update(&b,!gpio_get_level(BOOT_BUTTON),now_ms()));
}

/* USB stays useful in the field without a Python REPL. Commands are lines.
 * An imported card retains its old boot and time, so it appears as saved. */
static void console(bool screen_ok) {
    static char line[1536];
    static size_t used;
    static bool overlong;
    char buffer[128];
    int n=0;
    while (n<(int)sizeof(buffer)) {
        int c=console_read_byte();
        if (c<0) break;
        buffer[n++]=(char)c;
    }
    for (int i=0; i<n; i++) {
        char ch=buffer[i];
        if (ch!='\r' && ch!='\n') {
            if (used+1<sizeof(line)) line[used++]=ch;
            else overlong=true;
            continue;
        }
        line[used]=0;
        if (!overlong && used) {
            if (!strcmp(line,"dump") && mounted) storage_dump();
            else if (!strcmp(line,"screen")) display_dump();
            else if (!strncmp(line,"key ",4)) {
                const char *key=line+4;
                if (!strcmp(key,"tap")) handle_key(KEY_TAP);
                if (!strcmp(key,"hold")) handle_key(KEY_HOLD);
                if (!strcmp(key,"double")) handle_key(KEY_DOUBLE);
            }
            else if (!strcmp(line,"sleep")) enter_deep_sleep();
            else if (!strcmp(line,"dex")) {
                aviodex_for_each(serial_print_dex_cb);
                printf("SXDEX END %u\n", aviodex_count());
            }
            else if (!strcmp(line,"status"))
                printf("SXSTATUS %08"PRIx32" ready=%u bursts=%u polls=%u queue_peak=%u queue_full=%u filtered=%u idle_polls=%u "
                       "rearm_max_us=%u retries=%u deferred_drops=%u log=%u oled=%u dial=%u saved=%u menu=%u scope_cols=%u scope_samples=%u rssi_code=%d peak_code=%d scope_hits=%u wave_block=%u zoom=%u decoder_ram=%s bat_mv=%u bat_pct=%u screen_sleep=%u ble=%u ble_conn=%u dex=%u pin=%06lu\n",boot_id,atomic_load(&ready),
                       atomic_load(&bursts),atomic_load(&polls),atomic_load(&high_water),atomic_load(&full_queue),atomic_load(&filtered),atomic_load(&idle_polls),
                       atomic_load(&max_rearm_us),atomic_load(&restarts),atomic_load(&deferred),mounted,screen_ok,atomic_load(&applied_hz),
                       (unsigned)saved_hz,menu.open,menu.open?view.columns:0,menu.open?view.samples:0,
                       menu.open?view.level:-1,menu.open?view.strongest:-1,menu.open?view.triggers:0,
                       menu.open?(unsigned)view.block:0,menu.open && view.zoom,
                       decoder_workspace_internal()?"internal":"psram",bat_mv,bat_pct,screen_sleeping,
                       ble_aviodex_ready(),ble_aviodex_connected(),aviodex_count(),(unsigned long)ble_aviodex_passkey());
            else if (!strncmp(line,"import ",7) && mounted) {
                bool ok=storage_import(line+7);
                puts(ok?"SXIMPORT OK":"SXIMPORT ERROR");
            }
            fflush(stdout);
        }
        used=0; overlong=false;
    }
}

static void field_task(void *unused) {
    mounted=storage_init()==ESP_OK;
    if (mounted) aviodex_init();
    bool log_ok=mounted;
    bool oled=display_init()==ESP_OK, screen_ok=oled;
    history_set_boot(boot_id);
    if (mounted) storage_restore();
    gpio_config_t pin={.pin_bit_mask=1ULL<<BOOT_BUTTON,.mode=GPIO_MODE_INPUT,.pull_up_en=true};
    ESP_ERROR_CHECK(gpio_config(&pin));
    gpio_config_t led={.pin_bit_mask=1ULL<<LED_PIN,.mode=GPIO_MODE_OUTPUT};
    ESP_ERROR_CHECK(gpio_config(&led));
    gpio_set_level((gpio_num_t)LED_PIN, 0);
    bat_mv=battery_read_mv();
    bat_pct=battery_percent(bat_mv);
    int64_t last_save=-30000, last_draw=-1000, last_clock=now_ms(), last_bat=last_clock;
    last_activity_ms=last_clock;
    screen_sleeping=false;
    bool last_ble_conn=false;
    uint8_t trace[SAMPLES];
    while (true) {
        Result r;
        bool redraw=false;
        /* A waveform captured before Clear can finish decoding afterwards. */
        if (xQueueReceive(results,&r,pdMS_TO_TICKS(10)) && r.capture.last_ms>cleared_through_ms) {
            int64_t now=now_ms();
            if (r.length && !r.evidence_index) {
                Card c={.boot=boot_id,.ms=r.capture.last_ms,.length=r.length};
                memcpy(c.word,r.word,r.length);
                if (r.word[0]>>3==2) c.test_count=++test_count;
                history_add(c);
                if ((r.word[0]>>3)!=2) {
                    uint32_t icao=0;
                    char cs[9];
                    bool has_alt=false;
                    int32_t alt_ft=0;
                    extract_adsb_fields(r.word, r.length, &icao, cs, &has_alt, &alt_ft);
                    const LiveTrack *lt = live_track_update(icao, r.word, r.length, now);
                    bool is_new = aviodex_record(icao, cs, has_alt, alt_ft);
                    bool emg_now = is_emergency_track(lt);
                    if (emg_now) {
                        emergency_icao = icao;
                        emergency_ms = now;
                        if (lt->squawk[0]) strcpy(emergency_sq, lt->squawk);
                        else if (lt->emg == 4) strcpy(emergency_sq, "7600");
                        else if (lt->emg == 5) strcpy(emergency_sq, "7500");
                        else strcpy(emergency_sq, "7700");
                        wake_screen(now);
                    }
                    led_trigger(emg_now ? 6 : (is_new ? 2 : 1));
                    if (ble_aviodex_connected()) {
                        char pkt[240];
                        int pos = snprintf(pkt, sizeof(pkt),
                                           "{\"t\":\"pkt\",\"icao\":\"%06X\",\"cc\":\"%s\",\"cs\":\"%s\",\"alt\":%ld,\"has_alt\":%d,\"new\":%d,\"dex\":%u,\"bat\":%u",
                                           (unsigned)icao, aviodex_country(icao), cs,
                                           (long)alt_ft, has_alt ? 1 : 0, is_new ? 1 : 0,
                                           aviodex_count(), (unsigned)bat_pct);
                        if (lt && lt->cpr.fixed && now - lt->cpr.fix_ms <= 120000 && pos > 0 && pos < (int)sizeof(pkt) - 36) {
                            pos += snprintf(pkt + pos, sizeof(pkt) - (size_t)pos,
                                            ",\"lat\":%.5f,\"lon\":%.5f", lt->cpr.lat, lt->cpr.lon);
                        }
                        if (lt && lt->has_vel && pos > 0 && pos < (int)sizeof(pkt) - 24) {
                            pos += snprintf(pkt + pos, sizeof(pkt) - (size_t)pos,
                                            ",\"gs\":%d,\"trk\":%d", lt->gs_kt, lt->trk_deg);
                        }
                        if (lt && lt->has_vr && pos > 0 && pos < (int)sizeof(pkt) - 16) {
                            pos += snprintf(pkt + pos, sizeof(pkt) - (size_t)pos,
                                            ",\"vr\":%d", lt->vr_fpm);
                        }
                        if (lt && lt->has_status && lt->squawk[0] && pos > 0 && pos < (int)sizeof(pkt) - 16) {
                            pos += snprintf(pkt + pos, sizeof(pkt) - (size_t)pos,
                                            ",\"sq\":\"%s\"", lt->squawk);
                        }
                        if (lt && lt->has_status && lt->emg > 0 && pos > 0 && pos < (int)sizeof(pkt) - 12) {
                            pos += snprintf(pkt + pos, sizeof(pkt) - (size_t)pos,
                                            ",\"emg\":%d", lt->emg);
                        }
                        if (pos > 0 && pos < (int)sizeof(pkt) - 2) {
                            pkt[pos++] = '}';
                            pkt[pos] = 0;
                            ble_aviodex_notify_json(pkt);
                        }
                    }
                }
                wake_screen(now);
                redraw=true;
            }
            char line[1280];
            observation(line,sizeof(line),&r,boot_id,now,test_count,atomic_load(&deferred));
            printf("%s %"PRId64" %s\n",r.evidence_index?"SXSUPPORT":"SXOBS",now,line);
            if (r.length==7 && !r.evidence_index) {
                printf("SXDF11 %08"PRIx32" %"PRId64" ",boot_id,r.capture.last_ms);
                for (int i=0; i<7; i++) printf("%02x",r.word[i]);
                printf(" %u\n",r.evidence_count);
            }
            if (r.length || now-last_save>=30000) {
                log_ok=mounted && storage_save(line,r.length!=0);
                memcpy(trace,r.capture.raw,SAMPLES);
                have_trace=true;
                last_save=now;
            }
        }
        button();
        console(screen_ok);
        finish_save();
        int64_t now=now_ms();
        led_tick(now);
        if (ble_aviodex_poll_sync_request()) {
            aviodex_for_each(ble_send_dex_cb);
            char end_msg[96];
            snprintf(end_msg, sizeof(end_msg), "{\"t\":\"sync_end\",\"dex\":%u,\"bat\":%u}",
                     aviodex_count(), (unsigned)bat_pct);
            ble_aviodex_notify_json(end_msg);
        }
        if (now-last_bat>=5000) {
            bat_mv=battery_read_mv();
            bat_pct=battery_percent(bat_mv);
            last_bat=now;
        }
        if (ble_aviodex_connected()!=last_ble_conn) {
            last_ble_conn=ble_aviodex_connected();
            wake_screen(now);
            redraw=true;
        }
        if (menu.open) last_activity_ms=now;
        if (oled && !screen_sleeping && !menu.open && now-last_activity_ms>=SCREEN_SLEEP_MS) {
            display_sleep();
            screen_sleeping=true;
        }
        if (oled && !screen_sleeping && (redraw || now-last_draw>=100)) {
            Screen s;
            if (menu.open) {
                Scope snapshot;
                portENTER_CRITICAL(&scope_lock);
                memcpy(&snapshot,&scope,sizeof(snapshot));
                portEXIT_CRITICAL(&scope_lock);
                if (atomic_load(&failed_hz)==menu.hz) {
                    save_pending=false;
                    menu.hz=atomic_load(&requested_hz);
                    menu_message="PLL did not lock";
                }
                scope_view(&snapshot,menu.hz,now,&view);
                const char *message=menu_message;
                if (menu.hz!=atomic_load(&applied_hz)) message="Tuning...";
                menu_screen(&menu,&view,message,false,s);
                screen_ok=display_draw(s,NO_CARD,NULL,&view)==ESP_OK;
            } else {
                CardView card=history_screen(s,boot_id,now);
                overlay_status(s,card,now);
                char *notice=s[card==POSITION_CARD ? 7 : 6];
                if (!atomic_load(&ready)) strcpy(notice,atomic_load(&restarts)?"Radio retry":"Starting radio");
                if (!log_ok) strcpy(notice,"Log unavailable");
                screen_ok=display_draw(s,card,card==NO_CARD && have_trace && !s[6][0]?trace:NULL,NULL)==ESP_OK;
            }
            last_draw=now;
        }
        if (now-last_clock>=60000) {
            printf("SXCLOCK %08"PRIx32" %"PRId64" %u %u %u %u %u 0 %u\n",boot_id,now,
                   atomic_load(&bursts),atomic_load(&polls),atomic_load(&restarts),atomic_load(&high_water),
                   atomic_load(&full_queue),atomic_load(&deferred));
            last_clock=now;
        }
    }
}

void adsb_app_start(void) {
    gpio_deep_sleep_hold_dis();
    gpio_hold_dis((gpio_num_t)VEXT_PIN);
    rtc_gpio_deinit((gpio_num_t)BOOT_BUTTON);
    gpio_config_t power={.pin_bit_mask=1ULL<<VEXT_PIN,.mode=GPIO_MODE_OUTPUT};
    ESP_ERROR_CHECK(gpio_config(&power));
    ESP_ERROR_CHECK(gpio_set_level(VEXT_PIN,0)); /* Active-low peripheral supply. */
    vTaskDelay(pdMS_TO_TICKS(50));
    boot_id=esp_random();
    load_dial();
    /* The decoder's trellis workspace needs one large internal block. Take
     * it before the queues split the heap. */
    bool decoder_ok=decoder_init(report);
    captures=xQueueCreate(QUEUE_DEPTH,sizeof(Capture));
    results=xQueueCreate(16,sizeof(Result));
    ESP_ERROR_CHECK(captures && results && decoder_ok ? ESP_OK : ESP_ERR_NO_MEM);
    ESP_ERROR_CHECK(decoder_self_test() ? ESP_OK : ESP_ERR_INVALID_RESPONSE);
    ble_aviodex_init();
    printf("SXBLEPIN %06lu\n", (unsigned long)ble_aviodex_passkey());
    fflush(stdout);
    ESP_ERROR_CHECK(xTaskCreatePinnedToCore(field_task,"field",12288,NULL,3,NULL,0)==pdPASS
                    ? ESP_OK : ESP_ERR_NO_MEM);
    ESP_ERROR_CHECK(xTaskCreatePinnedToCore(decode_task,"decoder",24576,NULL,5,NULL,1)==pdPASS
                    ? ESP_OK : ESP_ERR_NO_MEM);
    ESP_ERROR_CHECK(xTaskCreatePinnedToCore(radio_task,"radio",8192,NULL,8,NULL,0)==pdPASS
                    ? ESP_OK : ESP_ERR_NO_MEM);
}
