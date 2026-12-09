/*
 * Wristpad – Pebble als Seitenblätterer, Pfeiltasten und Touchpad
 * für ein Android-Handy.
 *
 * Die Uhr schickt nur kleine Befehle per AppMessage an die Wristpad-App auf
 * dem Handy. Was dort passiert, stellt man in der Handy-App ein.
 *
 * Modus LESEN
 *   Up = zurück, Down = weiter, Select = weiter
 *   Touch: Tap rechts = weiter, Tap links = zurück, nach links wischen = weiter
 *
 * Modus PFEILE
 *   Up = hoch, Down = runter, Up lang = links, Down lang = rechts, Select = OK
 *   Touch: in eine Richtung wischen = Pfeil in diese Richtung, Tap = OK
 *
 * Modus MAUS (nur mit Touchscreen, z. B. Pebble Time 2)
 *   Finger ziehen = Zeiger bewegen, Tap = Klick, Tap halten = langer Druck
 *   Select = Klick, Up/Down = scrollen (halten wiederholt)
 *
 * Select lang wechselt den Modus.
 */
#include <pebble.h>

/* Befehle Uhr -> Handy. Müssen zu Protocol.kt passen. */
enum {
  CMD_HELLO = 0,
  CMD_NEXT = 1,
  CMD_PREV = 2,
  CMD_MOVE = 3,
  CMD_CLICK = 4,
  CMD_LONGCLICK = 5,
  CMD_SCROLL = 6,      /* Arg: 0 = hoch, 1 = runter */
  CMD_KEY = 7,
  CMD_MOUSE_ON = 8,
  CMD_MOUSE_OFF = 9,
};

enum { KEY_UP = 0, KEY_DOWN = 1, KEY_LEFT = 2, KEY_RIGHT = 3, KEY_OK = 4 };

typedef enum { MODE_READ = 0, MODE_ARROWS = 1, MODE_MOUSE = 2 } Mode;

#if defined(PBL_TOUCH)
#define MODE_COUNT 3
#else
#define MODE_COUNT 2
#endif

#define TAP_SLOP_PX 8          /* ab dieser Strecke ist es kein Tap mehr */
#define SWIPE_MIN_PX 25        /* Mindeststrecke fürs Wischen */
#define LONG_TAP_MS 550        /* Tap so lange halten = langer Druck */
#define RETRY_MS 150           /* Wartezeit nach fehlgeschlagenem Senden */
#define QUEUE_LEN 8

static Window *s_window;
static Layer *s_canvas;
static Mode s_mode = MODE_READ;
static char s_status[64] = "Suche Handy ...";
static char s_last[24] = "";
static char s_time[8] = "";

/* ---------- Senden: Warteschlange + aufsummierte Mausbewegung ---------- */

typedef struct {
  uint8_t cmd;
  uint8_t arg;
} Pending;

static Pending s_queue[QUEUE_LEN];
static int s_q_head;
static int s_q_count;
static int32_t s_acc_dx;
static int32_t s_acc_dy;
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

static int16_t prv_clamp16(int32_t v) {
  if (v > 2000) return 2000;
  if (v < -2000) return -2000;
  return (int16_t)v;
}

/*
 * Es ist immer höchstens eine Nachricht unterwegs. Befehle warten in der
 * Schlange; Mausbewegungen, die währenddessen anfallen, werden aufsummiert
 * und als eine Bewegung geschickt. So staut sich bei langsamem Bluetooth
 * nichts auf.
 */
static void prv_pump(void) {
  if (s_outbox_busy) return;

  bool from_queue = s_q_count > 0;
  bool has_move = s_acc_dx != 0 || s_acc_dy != 0;
  if (!from_queue && !has_move) return;

  DictionaryIterator *it;
  if (app_message_outbox_begin(&it) != APP_MSG_OK) return;

  int16_t dx = 0, dy = 0;
  if (from_queue) {
    Pending p = s_queue[s_q_head];
    dict_write_uint8(it, MESSAGE_KEY_Cmd, p.cmd);
    dict_write_uint8(it, MESSAGE_KEY_Arg, p.arg);
  } else {
    dx = prv_clamp16(s_acc_dx);
    dy = prv_clamp16(s_acc_dy);
    dict_write_uint8(it, MESSAGE_KEY_Cmd, CMD_MOVE);
    dict_write_int16(it, MESSAGE_KEY_Dx, dx);
    dict_write_int16(it, MESSAGE_KEY_Dy, dy);
  }
  if (app_message_outbox_send() != APP_MSG_OK) return;

  s_outbox_busy = true;
  if (from_queue) {
    s_q_head = (s_q_head + 1) % QUEUE_LEN;
    s_q_count--;
  } else {
    s_acc_dx -= dx;
    s_acc_dy -= dy;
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

/* ---------- Uhrzeit ---------- */

static void prv_update_time(void) {
  clock_copy_time_string(s_time, sizeof(s_time));
  if (s_canvas) layer_mark_dirty(s_canvas);
}

static void prv_tick(struct tm *t, TimeUnits changed) {
  prv_update_time();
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
  if (s_mode == MODE_MOUSE && m != MODE_MOUSE) prv_enqueue(CMD_MOUSE_OFF, 0);
  if (m == MODE_MOUSE && s_mode != MODE_MOUSE) prv_enqueue(CMD_MOUSE_ON, 0);
  s_mode = m;
  s_acc_dx = s_acc_dy = 0;
  s_last[0] = '\0';
  vibes_short_pulse();
  window_set_click_config_provider(s_window, prv_click_config);
  layer_mark_dirty(s_canvas);
}

/* ---------- Tasten ---------- */

static void prv_up(ClickRecognizerRef r, void *ctx) {
  switch (s_mode) {
    case MODE_READ: prv_page(false); break;
    case MODE_ARROWS: prv_key(KEY_UP); break;
    case MODE_MOUSE: prv_enqueue(CMD_SCROLL, 0); prv_show("scrollen ^"); break;
  }
}

static void prv_down(ClickRecognizerRef r, void *ctx) {
  switch (s_mode) {
    case MODE_READ: prv_page(true); break;
    case MODE_ARROWS: prv_key(KEY_DOWN); break;
    case MODE_MOUSE: prv_enqueue(CMD_SCROLL, 1); prv_show("scrollen v"); break;
  }
}

static void prv_up_long(ClickRecognizerRef r, void *ctx) {
  prv_key(KEY_LEFT);
}

static void prv_down_long(ClickRecognizerRef r, void *ctx) {
  prv_key(KEY_RIGHT);
}

static void prv_select(ClickRecognizerRef r, void *ctx) {
  switch (s_mode) {
    case MODE_READ: prv_page(true); break;
    case MODE_ARROWS: prv_key(KEY_OK); break;
    case MODE_MOUSE: prv_enqueue(CMD_CLICK, 0); prv_show("Klick"); break;
  }
}

static void prv_select_long(ClickRecognizerRef r, void *ctx) {
  prv_set_mode((Mode)((s_mode + 1) % MODE_COUNT));
}

static void prv_click_config(void *ctx) {
  if (s_mode == MODE_MOUSE) {
    window_single_repeating_click_subscribe(BUTTON_ID_UP, 150, prv_up);
    window_single_repeating_click_subscribe(BUTTON_ID_DOWN, 150, prv_down);
  } else {
    window_single_click_subscribe(BUTTON_ID_UP, prv_up);
    window_single_click_subscribe(BUTTON_ID_DOWN, prv_down);
  }
  if (s_mode == MODE_ARROWS) {
    window_long_click_subscribe(BUTTON_ID_UP, 500, prv_up_long, NULL);
    window_long_click_subscribe(BUTTON_ID_DOWN, 500, prv_down_long, NULL);
  }
  window_single_click_subscribe(BUTTON_ID_SELECT, prv_select);
  window_long_click_subscribe(BUTTON_ID_SELECT, 600, prv_select_long, NULL);
}

/* ---------- Touch (nur Uhren mit Touchscreen, z. B. Pebble Time 2) ---------- */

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
      int step_x = e->x - s_touch_last.x;
      int step_y = e->y - s_touch_last.y;
      s_touch_last = GPoint(e->x, e->y);
      if (abs(e->x - s_touch_start.x) > TAP_SLOP_PX || abs(e->y - s_touch_start.y) > TAP_SLOP_PX) {
        s_touch_moved = true;
      }
      if (s_mode == MODE_MOUSE && s_touch_moved) {
        s_acc_dx += step_x;
        s_acc_dy += step_y;
        prv_pump();
      }
      break;
    }

    case TouchEvent_Liftoff: {
      if (!s_touch_down) break;
      s_touch_down = false;
      int dx = s_touch_last.x - s_touch_start.x;
      int dy = s_touch_last.y - s_touch_start.y;
      bool tap = !s_touch_moved;
      GRect b = layer_get_bounds(s_canvas);

      if (s_mode == MODE_READ) {
        if (tap) prv_page(s_touch_start.x >= b.size.w / 2);
        else if (dx <= -SWIPE_MIN_PX) prv_page(true);   /* nach links wischen = umblättern wie im Buch */
        else if (dx >= SWIPE_MIN_PX) prv_page(false);
      } else if (s_mode == MODE_ARROWS) {
        if (tap) {
          prv_key(KEY_OK);
        } else if (abs(dx) >= abs(dy)) {
          if (abs(dx) >= SWIPE_MIN_PX) prv_key(dx > 0 ? KEY_RIGHT : KEY_LEFT);
        } else if (abs(dy) >= SWIPE_MIN_PX) {
          prv_key(dy > 0 ? KEY_DOWN : KEY_UP);
        }
      } else if (tap) {
        bool long_press = prv_now_ms() - s_touch_start_ms >= LONG_TAP_MS;
        prv_enqueue(long_press ? CMD_LONGCLICK : CMD_CLICK, 0);
        prv_show(long_press ? "langer Druck" : "Klick");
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
  static const char *titles[] = { "LESEN", "PFEILE", "MAUS" };

  GColor head = PBL_IF_COLOR_ELSE(
    s_mode == MODE_READ ? GColorBulgarianRose : (s_mode == MODE_ARROWS ? GColorOxfordBlue : GColorDarkGreen),
    GColorBlack);
  graphics_context_set_fill_color(ctx, head);
  graphics_fill_rect(ctx, GRect(0, 0, b.size.w, 40), 0, GCornerNone);
  graphics_context_set_text_color(ctx, GColorWhite);
  /* Schmale Uhren (144 px): kleinere Schrift, damit Titel und Uhrzeit nebeneinander passen. */
  GFont title_font = fonts_get_system_font(b.size.w < 180 ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_28_BOLD);
  graphics_draw_text(ctx, titles[s_mode], title_font,
                     GRect(6, 2, b.size.w - 12, 34), GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
  graphics_draw_text(ctx, s_time, fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD),
                     GRect(6, 6, b.size.w - 12, 30), GTextOverflowModeTrailingEllipsis, GTextAlignmentRight, NULL);

  const char *hint;
  switch (s_mode) {
    case MODE_ARROWS:
      hint = "Up/Down: hoch/runter\nlang: links/rechts\nSelect: OK\nSelect lang: weiter";
      break;
    case MODE_MOUSE:
      hint = "Ziehen: Zeiger\nTap: Klick, halten: lang\nUp/Down: scrollen\nSelect lang: weiter";
      break;
    default:
      hint = "Up: zurück\nDown/Select: weiter\n\nSelect lang: Modus";
      break;
  }
  graphics_context_set_text_color(ctx, GColorBlack);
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
  s_canvas = NULL;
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

  prv_update_time();
  tick_timer_service_subscribe(MINUTE_UNIT, prv_tick);

  /* Handy begrüßen, damit es seinen Status zurückschickt. */
  prv_enqueue(CMD_HELLO, 0);
}

static void prv_deinit(void) {
  tick_timer_service_unsubscribe();
  window_destroy(s_window);
}

int main(void) {
  prv_init();
  app_event_loop();
  prv_deinit();
}
