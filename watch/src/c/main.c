/*
 * Wristpad – Pebble als Seitenblätterer und Touchpad für ein Android-Handy.
 *
 * Die Uhr schickt nur kleine Befehle per AppMessage an die Android-Companion-App.
 * Was der Befehl auf dem Handy auslöst (Tap, Taste, Mausbewegung), entscheidet
 * das Handy.
 *
 * Modus LESEN
 *   Up = zurück, Down = weiter, Select = weiter
 *   Touch: Tap rechts = weiter, Tap links = zurück, Wischen nach links = weiter
 *   Select lang = in den Maus-Modus wechseln
 *
 * Modus MAUS (nur sinnvoll mit Touchscreen, z. B. Pebble Time 2)
 *   Finger ziehen = Zeiger bewegen, kurzer Tap = Linksklick,
 *   Tap lang halten = Rechtsklick
 *   Select = Linksklick, Up/Down = scrollen (halten wiederholt)
 *   Select lang = zurück in den Lese-Modus
 */
#include <pebble.h>

/* Befehle Uhr -> Handy. Müssen zu Protocol.kt passen. */
enum {
  CMD_HELLO = 0,
  CMD_NEXT = 1,
  CMD_PREV = 2,
  CMD_MOVE = 3,
  CMD_CLICK = 4,
  CMD_RCLICK = 5,
  CMD_SCROLL = 6,
};

typedef enum { MODE_READ = 0, MODE_MOUSE = 1 } Mode;

#define TAP_SLOP_PX 6          /* ab dieser Strecke ist es kein Tap mehr */
#define SWIPE_MIN_PX 30        /* Mindeststrecke für Wischen im Lese-Modus */
#define LONG_TAP_MS 550        /* Tap so lange halten = Rechtsklick */
#define RETRY_MS 120           /* Wartezeit nach fehlgeschlagenem Senden */
#define QUEUE_LEN 8

static Window *s_window;
static Layer *s_canvas;
static Mode s_mode = MODE_READ;
static char s_status[64] = "Warte auf Handy ...";
static uint32_t s_sent_pages;

/* ---------- Senden mit Warteschlange und Zusammenfassen ---------- */

typedef struct {
  uint8_t cmd;
  int16_t a;
  int16_t b;
} Pending;

static Pending s_queue[QUEUE_LEN];
static int s_q_head;
static int s_q_count;
static int32_t s_acc_dx;
static int32_t s_acc_dy;
static bool s_outbox_busy;
static AppTimer *s_retry_timer;

static void prv_pump(void);

static void prv_enqueue(uint8_t cmd, int16_t a, int16_t b) {
  if (s_q_count >= QUEUE_LEN) {
    /* Voll: ältesten Befehl verwerfen, damit die Uhr nicht hängt. */
    s_q_head = (s_q_head + 1) % QUEUE_LEN;
    s_q_count--;
  }
  int idx = (s_q_head + s_q_count) % QUEUE_LEN;
  s_queue[idx] = (Pending){ .cmd = cmd, .a = a, .b = b };
  s_q_count++;
  prv_pump();
}

static int16_t prv_clamp16(int32_t v) {
  if (v > 32000) return 32000;
  if (v < -32000) return -32000;
  return (int16_t)v;
}

/*
 * Es ist immer höchstens eine Nachricht unterwegs. Mausbewegungen, die in der
 * Zwischenzeit anfallen, werden aufsummiert und als eine Bewegung geschickt.
 * So staut sich nichts auf, wenn Bluetooth langsam ist.
 */
static void prv_pump(void) {
  if (s_outbox_busy) return;

  Pending p;
  bool from_queue = false;
  if (s_q_count > 0) {
    p = s_queue[s_q_head];
    from_queue = true;
  } else if (s_acc_dx != 0 || s_acc_dy != 0) {
    p = (Pending){ .cmd = CMD_MOVE, .a = prv_clamp16(s_acc_dx), .b = prv_clamp16(s_acc_dy) };
  } else {
    return;
  }

  DictionaryIterator *it;
  if (app_message_outbox_begin(&it) != APP_MSG_OK) return;
  dict_write_uint8(it, MESSAGE_KEY_Cmd, p.cmd);
  if (p.cmd == CMD_MOVE || p.cmd == CMD_SCROLL) {
    dict_write_int16(it, MESSAGE_KEY_Dx, p.a);
    dict_write_int16(it, MESSAGE_KEY_Dy, p.b);
  }
  if (app_message_outbox_send() != APP_MSG_OK) return;

  s_outbox_busy = true;
  if (from_queue) {
    s_q_head = (s_q_head + 1) % QUEUE_LEN;
    s_q_count--;
  } else {
    s_acc_dx -= p.a;
    s_acc_dy -= p.b;
  }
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
  snprintf(s_status, sizeof(s_status), "Senden fehlgeschlagen (%d)", (int)reason);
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

static void prv_page(bool next) {
  prv_enqueue(next ? CMD_NEXT : CMD_PREV, 0, 0);
  s_sent_pages++;
  layer_mark_dirty(s_canvas);
}

static void prv_click_config(void *ctx);

static void prv_set_mode(Mode m) {
  s_mode = m;
  s_acc_dx = s_acc_dy = 0;
  vibes_short_pulse();
  window_set_click_config_provider(s_window, prv_click_config);
  layer_mark_dirty(s_canvas);
}

/* ---------- Tasten ---------- */

static void prv_up(ClickRecognizerRef r, void *ctx) {
  if (s_mode == MODE_READ) prv_page(false);
  else prv_enqueue(CMD_SCROLL, 0, 1);    /* Rad nach oben */
}

static void prv_down(ClickRecognizerRef r, void *ctx) {
  if (s_mode == MODE_READ) prv_page(true);
  else prv_enqueue(CMD_SCROLL, 0, -1);   /* Rad nach unten */
}

static void prv_select(ClickRecognizerRef r, void *ctx) {
  if (s_mode == MODE_READ) prv_page(true);
  else prv_enqueue(CMD_CLICK, 0, 0);
}

static void prv_select_long(ClickRecognizerRef r, void *ctx) {
  prv_set_mode(s_mode == MODE_READ ? MODE_MOUSE : MODE_READ);
}

static void prv_click_config(void *ctx) {
  if (s_mode == MODE_MOUSE) {
    window_single_repeating_click_subscribe(BUTTON_ID_UP, 120, prv_up);
    window_single_repeating_click_subscribe(BUTTON_ID_DOWN, 120, prv_down);
  } else {
    window_single_click_subscribe(BUTTON_ID_UP, prv_up);
    window_single_click_subscribe(BUTTON_ID_DOWN, prv_down);
  }
  window_single_click_subscribe(BUTTON_ID_SELECT, prv_select);
  window_long_click_subscribe(BUTTON_ID_SELECT, 600, prv_select_long, NULL);
}

/* ---------- Touch (nur Uhren mit Touchscreen) ---------- */

#if defined(PBL_TOUCH)
static bool s_touch_down;
static bool s_touch_moved;
static GPoint s_touch_start;
static GPoint s_touch_last;
static uint32_t s_touch_start_ms;

static uint32_t prv_now_ms(void) {
  time_t s;
  uint16_t ms;
  time_ms(&s, &ms);
  return (uint32_t)s * 1000u + ms;
}

static void prv_touch_begin(int16_t x, int16_t y) {
  s_touch_down = true;
  s_touch_moved = false;
  s_touch_start = s_touch_last = GPoint(x, y);
  s_touch_start_ms = prv_now_ms();
}

static void prv_touch_handler(const TouchEvent *e, void *ctx) {
  switch (e->type) {
    case TouchEvent_Touchdown:
      prv_touch_begin(e->x, e->y);
      break;

    case TouchEvent_PositionUpdate: {
      if (!s_touch_down) {
        prv_touch_begin(e->x, e->y);
        break;
      }
      int dx = e->x - s_touch_last.x;
      int dy = e->y - s_touch_last.y;
      s_touch_last = GPoint(e->x, e->y);
      if (abs(e->x - s_touch_start.x) > TAP_SLOP_PX || abs(e->y - s_touch_start.y) > TAP_SLOP_PX) {
        s_touch_moved = true;
      }
      if (s_mode == MODE_MOUSE && s_touch_moved) {
        s_acc_dx += dx;
        s_acc_dy += dy;
        prv_pump();
      }
      break;
    }

    case TouchEvent_Liftoff: {
      if (!s_touch_down) break;
      s_touch_down = false;
      int total_dx = s_touch_last.x - s_touch_start.x;
      uint32_t held = prv_now_ms() - s_touch_start_ms;
      GRect b = layer_get_bounds(s_canvas);

      if (s_mode == MODE_READ) {
        if (!s_touch_moved) {
          prv_page(s_touch_start.x >= b.size.w / 2);
        } else if (total_dx <= -SWIPE_MIN_PX) {
          prv_page(true);   /* nach links wischen = umblättern wie im Buch */
        } else if (total_dx >= SWIPE_MIN_PX) {
          prv_page(false);
        }
      } else if (!s_touch_moved) {
        prv_enqueue(held >= LONG_TAP_MS ? CMD_RCLICK : CMD_CLICK, 0, 0);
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
  bool mouse = (s_mode == MODE_MOUSE);

  graphics_context_set_fill_color(ctx, PBL_IF_COLOR_ELSE(mouse ? GColorOxfordBlue : GColorBulgarianRose, GColorBlack));
  graphics_fill_rect(ctx, GRect(0, 0, b.size.w, 40), 0, GCornerNone);
  graphics_context_set_text_color(ctx, GColorWhite);
  graphics_draw_text(ctx, mouse ? "MAUS" : "LESEN", fonts_get_system_font(FONT_KEY_GOTHIC_28_BOLD),
                     GRect(0, 2, b.size.w, 34), GTextOverflowModeTrailingEllipsis, GTextAlignmentCenter, NULL);

  graphics_context_set_text_color(ctx, GColorBlack);
  GFont body = fonts_get_system_font(FONT_KEY_GOTHIC_18);
  const char *hint;
  static char read_hint[96];
  if (mouse) {
#if defined(PBL_TOUCH)
    hint = "Ziehen: Zeiger\nTap: Klick, lang: Rechtsklick\nUp/Down: Scrollen\nSelect lang: Lesen";
#else
    hint = "Kein Touchscreen.\nSelect: Klick\nUp/Down: Scrollen\nSelect lang: Lesen";
#endif
  } else {
    snprintf(read_hint, sizeof(read_hint),
             "Up: zurück\nDown/Select: weiter\nSelect lang: Maus\n\nGeblättert: %lu",
             (unsigned long)s_sent_pages);
    hint = read_hint;
  }
  graphics_draw_text(ctx, hint, body, GRect(6, 44, b.size.w - 12, b.size.h - 90),
                     GTextOverflowModeWordWrap, GTextAlignmentLeft, NULL);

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
  } else {
    strncpy(s_status, "Touch aus: Einstellungen > Display > Touch", sizeof(s_status) - 1);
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
  prv_enqueue(CMD_HELLO, 0, 0);
}

static void prv_deinit(void) {
  window_destroy(s_window);
}

int main(void) {
  prv_init();
  app_event_loop();
  prv_deinit();
}
