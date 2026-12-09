/*
 * Wristpad – Pebble als Seitenblätterer und Pfeiltasten-Fernbedienung
 * für ein Android-Handy.
 *
 * Die Uhr schickt nur kleine Befehle per AppMessage an die Wristpad-App auf
 * dem Handy. Was dort passiert (Tippen, Wischen, Pfeiltaste), stellt man in
 * der Handy-App ein.
 *
 * Modus LESEN
 *   Up = zurück, Down = weiter, Select = weiter
 *   Touch: Tap rechts = weiter, Tap links = zurück, nach links wischen = weiter
 *
 * Modus PFEILE
 *   Up = hoch, Down = runter, Up lang = links, Down lang = rechts, Select = OK
 *   Touch: in eine Richtung wischen = Pfeil in diese Richtung, Tap = OK
 *
 * Select lang wechselt zwischen den Modi.
 */
#include <pebble.h>

/* Befehle Uhr -> Handy. Müssen zu Protocol.kt passen. */
enum {
  CMD_HELLO = 0,
  CMD_NEXT = 1,
  CMD_PREV = 2,
  CMD_KEY = 7,
};

enum { KEY_UP = 0, KEY_DOWN = 1, KEY_LEFT = 2, KEY_RIGHT = 3, KEY_OK = 4 };

typedef enum { MODE_READ = 0, MODE_ARROWS = 1 } Mode;

#define TAP_SLOP_PX 8          /* ab dieser Strecke ist es kein Tap mehr */
#define SWIPE_MIN_PX 25        /* Mindeststrecke fürs Wischen */
#define RETRY_MS 150           /* Wartezeit nach fehlgeschlagenem Senden */
#define QUEUE_LEN 8

static Window *s_window;
static Layer *s_canvas;
static Mode s_mode = MODE_READ;
static char s_status[64] = "Suche Handy ...";
static char s_last[24] = "";

/* ---------- Senden mit Warteschlange ---------- */

typedef struct {
  uint8_t cmd;
  uint8_t arg;
} Pending;

static Pending s_queue[QUEUE_LEN];
static int s_q_head;
static int s_q_count;
static bool s_outbox_busy;
static AppTimer *s_retry_timer;

static void prv_pump(void);

static void prv_enqueue(uint8_t cmd, uint8_t arg) {
  if (s_q_count >= QUEUE_LEN) {
    /* Voll: ältesten Befehl verwerfen, damit die Uhr nicht hängt. */
    s_q_head = (s_q_head + 1) % QUEUE_LEN;
    s_q_count--;
  }
  s_queue[(s_q_head + s_q_count) % QUEUE_LEN] = (Pending){ .cmd = cmd, .arg = arg };
  s_q_count++;
  prv_pump();
}

/* Es ist immer höchstens eine Nachricht unterwegs; der Rest wartet in der Schlange. */
static void prv_pump(void) {
  if (s_outbox_busy || s_q_count == 0) return;

  Pending p = s_queue[s_q_head];
  DictionaryIterator *it;
  if (app_message_outbox_begin(&it) != APP_MSG_OK) return;
  dict_write_uint8(it, MESSAGE_KEY_Cmd, p.cmd);
  dict_write_uint8(it, MESSAGE_KEY_Arg, p.arg);
  if (app_message_outbox_send() != APP_MSG_OK) return;

  s_outbox_busy = true;
  s_q_head = (s_q_head + 1) % QUEUE_LEN;
  s_q_count--;
}

static void prv_retry_cb(void *ctx) {
  s_retry_timer = NULL;
  prv_pump();
}

static void prv_outbox_sent(DictionaryIterator *it, void *ctx) {
  s_outbox_busy = false;
  prv_pump();
}

static void prv_outbox_failed(DictionaryIterator *it, AppMessageResult reason, void *ctx) {
  s_outbox_busy = false;
  snprintf(s_status, sizeof(s_status), "Handy antwortet nicht (%d)", (int)reason);
  layer_mark_dirty(s_canvas);
  if (!s_retry_timer) s_retry_timer = app_timer_register(RETRY_MS, prv_retry_cb, NULL);
}

static void prv_inbox_received(DictionaryIterator *it, void *ctx) {
  Tuple *t = dict_find(it, MESSAGE_KEY_Status);
  if (t && t->type == TUPLE_CSTRING) {
    strncpy(s_status, t->value->cstring, sizeof(s_status) - 1);
    s_status[sizeof(s_status) - 1] = '\0';
    layer_mark_dirty(s_canvas);
  }
}

/* ---------- Aktionen ---------- */

static void prv_show(const char *what) {
  strncpy(s_last, what, sizeof(s_last) - 1);
  s_last[sizeof(s_last) - 1] = '\0';
  layer_mark_dirty(s_canvas);
}

static void prv_page(bool next) {
  prv_enqueue(next ? CMD_NEXT : CMD_PREV, 0);
  prv_show(next ? "weiter >" : "< zurück");
}

static void prv_key(uint8_t key) {
  static const char *names[] = { "hoch", "runter", "links", "rechts", "OK" };
  prv_enqueue(CMD_KEY, key);
  prv_show(names[key]);
}

static void prv_click_config(void *ctx);

static void prv_set_mode(Mode m) {
  s_mode = m;
  s_last[0] = '\0';
  vibes_short_pulse();
  window_set_click_config_provider(s_window, prv_click_config);
  layer_mark_dirty(s_canvas);
}

/* ---------- Tasten ---------- */

static void prv_up(ClickRecognizerRef r, void *ctx) {
  if (s_mode == MODE_READ) prv_page(false);
  else prv_key(KEY_UP);
}

static void prv_down(ClickRecognizerRef r, void *ctx) {
  if (s_mode == MODE_READ) prv_page(true);
  else prv_key(KEY_DOWN);
}

static void prv_up_long(ClickRecognizerRef r, void *ctx) {
  prv_key(KEY_LEFT);
}

static void prv_down_long(ClickRecognizerRef r, void *ctx) {
  prv_key(KEY_RIGHT);
}

static void prv_select(ClickRecognizerRef r, void *ctx) {
  if (s_mode == MODE_READ) prv_page(true);
  else prv_key(KEY_OK);
}

static void prv_select_long(ClickRecognizerRef r, void *ctx) {
  prv_set_mode(s_mode == MODE_READ ? MODE_ARROWS : MODE_READ);
}

static void prv_click_config(void *ctx) {
  window_single_click_subscribe(BUTTON_ID_UP, prv_up);
  window_single_click_subscribe(BUTTON_ID_DOWN, prv_down);
  window_single_click_subscribe(BUTTON_ID_SELECT, prv_select);
  window_long_click_subscribe(BUTTON_ID_SELECT, 600, prv_select_long, NULL);
  if (s_mode == MODE_ARROWS) {
    window_long_click_subscribe(BUTTON_ID_UP, 500, prv_up_long, NULL);
    window_long_click_subscribe(BUTTON_ID_DOWN, 500, prv_down_long, NULL);
  }
}

/* ---------- Touch (nur Uhren mit Touchscreen, z. B. Pebble Time 2) ---------- */

#if defined(PBL_TOUCH)
static bool s_touch_down;
static GPoint s_touch_start;
static GPoint s_touch_last;

static void prv_touch_handler(const TouchEvent *e, void *ctx) {
  switch (e->type) {
    case TouchEvent_Touchdown:
      s_touch_down = true;
      s_touch_start = s_touch_last = GPoint(e->x, e->y);
      break;

    case TouchEvent_PositionUpdate:
      if (!s_touch_down) {
        s_touch_down = true;
        s_touch_start = GPoint(e->x, e->y);
      }
      s_touch_last = GPoint(e->x, e->y);
      break;

    case TouchEvent_Liftoff: {
      if (!s_touch_down) break;
      s_touch_down = false;
      int dx = s_touch_last.x - s_touch_start.x;
      int dy = s_touch_last.y - s_touch_start.y;
      bool tap = abs(dx) <= TAP_SLOP_PX && abs(dy) <= TAP_SLOP_PX;
      GRect b = layer_get_bounds(s_canvas);

      if (s_mode == MODE_READ) {
        if (tap) prv_page(s_touch_start.x >= b.size.w / 2);
        else if (dx <= -SWIPE_MIN_PX) prv_page(true);   /* nach links wischen = umblättern wie im Buch */
        else if (dx >= SWIPE_MIN_PX) prv_page(false);
      } else {
        if (tap) {
          prv_key(KEY_OK);
        } else if (abs(dx) >= abs(dy)) {
          if (abs(dx) >= SWIPE_MIN_PX) prv_key(dx > 0 ? KEY_RIGHT : KEY_LEFT);
        } else if (abs(dy) >= SWIPE_MIN_PX) {
          prv_key(dy > 0 ? KEY_DOWN : KEY_UP);
        }
      }
      break;
    }

    default:
      break;
  }
}
#endif

/* ---------- Zeichnen ---------- */

static void prv_draw(Layer *layer, GContext *ctx) {
  GRect b = layer_get_bounds(layer);
  bool arrows = (s_mode == MODE_ARROWS);

  graphics_context_set_fill_color(ctx, PBL_IF_COLOR_ELSE(arrows ? GColorOxfordBlue : GColorBulgarianRose, GColorBlack));
  graphics_fill_rect(ctx, GRect(0, 0, b.size.w, 40), 0, GCornerNone);
  graphics_context_set_text_color(ctx, GColorWhite);
  graphics_draw_text(ctx, arrows ? "PFEILE" : "LESEN", fonts_get_system_font(FONT_KEY_GOTHIC_28_BOLD),
                     GRect(0, 2, b.size.w, 34), GTextOverflowModeTrailingEllipsis, GTextAlignmentCenter, NULL);

  graphics_context_set_text_color(ctx, GColorBlack);
  const char *hint = arrows
    ? "Up/Down: hoch/runter\nlang: links/rechts\nSelect: OK\nSelect lang: Lesen"
    : "Up: zurück\nDown/Select: weiter\n\nSelect lang: Pfeile";
  graphics_draw_text(ctx, hint, fonts_get_system_font(FONT_KEY_GOTHIC_18), GRect(6, 44, b.size.w - 12, 90),
                     GTextOverflowModeWordWrap, GTextAlignmentLeft, NULL);

  /* Letzte Aktion groß, damit man sieht, dass der Druck angekommen ist. */
  graphics_draw_text(ctx, s_last, fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD),
                     GRect(0, b.size.h - 78, b.size.w, 30),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentCenter, NULL);

  graphics_context_set_text_color(ctx, PBL_IF_COLOR_ELSE(GColorDarkGray, GColorBlack));
  graphics_draw_text(ctx, s_status, fonts_get_system_font(FONT_KEY_GOTHIC_14),
                     GRect(4, b.size.h - 42, b.size.w - 8, 40),
                     GTextOverflowModeWordWrap, GTextAlignmentCenter, NULL);
}

/* ---------- Lebenszyklus ---------- */

static void prv_window_load(Window *w) {
  Layer *root = window_get_root_layer(w);
  s_canvas = layer_create(layer_get_bounds(root));
  layer_set_update_proc(s_canvas, prv_draw);
  layer_add_child(root, s_canvas);
}

static void prv_window_unload(Window *w) {
  layer_destroy(s_canvas);
}

static void prv_window_appear(Window *w) {
#if defined(PBL_TOUCH)
  if (touch_service_is_enabled()) {
    touch_service_subscribe(prv_touch_handler, NULL);
  }
#endif
}

static void prv_window_disappear(Window *w) {
#if defined(PBL_TOUCH)
  touch_service_unsubscribe();
#endif
}

static void prv_init(void) {
  app_message_register_inbox_received(prv_inbox_received);
  app_message_register_outbox_sent(prv_outbox_sent);
  app_message_register_outbox_failed(prv_outbox_failed);
  app_message_open(128, 64);

  s_window = window_create();
  window_set_click_config_provider(s_window, prv_click_config);
  window_set_window_handlers(s_window, (WindowHandlers){
    .load = prv_window_load,
    .unload = prv_window_unload,
    .appear = prv_window_appear,
    .disappear = prv_window_disappear,
  });
  window_stack_push(s_window, true);

  /* Handy begrüßen, damit es seinen Status zurückschickt. */
  prv_enqueue(CMD_HELLO, 0);
}

static void prv_deinit(void) {
  window_destroy(s_window);
}

int main(void) {
  prv_init();
  app_event_loop();
  prv_deinit();
}
