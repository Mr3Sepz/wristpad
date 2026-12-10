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
 * Modus ANDROID (die drei Android-Tasten)
 *   Up = Zurück, Select = Startseite (Home), Down = Letzte Apps
 *   Touch: nach rechts wischen = Zurück, Tap = Home, nach oben wischen = Letzte Apps
 *
 * Modus MAUS (nur mit Touchscreen, z. B. Pebble Time 2)
 *   Finger ziehen = Zeiger bewegen, Tap = Klick, Tap halten = langer Druck
 *   Select = Klick, Select doppelt = Tempo (präzise / normal / schnell),
 *   Up/Down = scrollen (halten wiederholt)
 *
 * Select lang wechselt den Modus. Modus und Tempo bleiben gespeichert.
 *
 * Für Store-Screenshots kann man mit SHOT_MODE=<0|1|2> bauen: Dann startet
 * die App im gewünschten Modus mit Beispiel-Status und sendet nichts.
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
  CMD_SPEED = 10,      /* Arg: 0 = präzise, 1 = normal, 2 = schnell */
  CMD_SYSTEM = 11,     /* Arg: SYS_* */
};

enum { SYS_BACK = 0, SYS_HOME = 1, SYS_RECENTS = 2 };

enum { KEY_UP = 0, KEY_DOWN = 1, KEY_LEFT = 2, KEY_RIGHT = 3, KEY_OK = 4 };

typedef enum { MODE_READ = 0, MODE_ARROWS = 1, MODE_SYSTEM = 2, MODE_MOUSE = 3 } Mode;

#if defined(PBL_TOUCH)
#define MODE_COUNT 4
#else
#define MODE_COUNT 3
#endif

#define SPEED_COUNT 3
#define PERSIST_MODE 3          /* bis 0.4: Schlüssel 1 mit anderer Modus-Nummerierung */
#define PERSIST_SPEED 2

#define TAP_SLOP_PX 8          /* ab dieser Strecke ist es kein Tap mehr */
#define SWIPE_MIN_PX 25        /* Mindeststrecke fürs Wischen */
#define LONG_TAP_MS 550        /* Tap so lange halten = langer Druck */
#define RETRY_MS 150           /* Wartezeit nach fehlgeschlagenem Senden */
#define FLASH_MS 180           /* so lange leuchtet die gedrückte Taste auf */
#define QUEUE_LEN 8

typedef enum { CONN_SEARCHING, CONN_OK, CONN_ERROR } Conn;

static Window *s_window;
static Layer *s_canvas;
static Mode s_mode = MODE_READ;
static int s_speed = 1;
static Conn s_conn = CONN_SEARCHING;
static char s_status[64] = "Suche Handy ...";
static char s_last[24] = "";
static char s_time[8] = "";
static int s_flash = -1;              /* ButtonId, die gerade aufleuchtet */
static AppTimer *s_flash_timer;

static const char *const SPEED_NAMES[] = { "präzise", "normal", "schnell" };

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
#ifdef SHOT_MODE
  return;
#endif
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
  if (s_conn != CONN_OK) {
    s_conn = CONN_OK;
    layer_mark_dirty(s_canvas);
  }
  prv_pump();
}

static void prv_outbox_failed(DictionaryIterator *it, AppMessageResult reason, void *ctx) {
  s_outbox_busy = false;
  s_conn = CONN_ERROR;
  strncpy(s_status, "Handy-App antwortet nicht", sizeof(s_status) - 1);
  layer_mark_dirty(s_canvas);
  if (!s_retry_timer) s_retry_timer = app_timer_register(RETRY_MS, prv_retry_cb, NULL);
}

static void prv_inbox_received(DictionaryIterator *it, void *ctx) {
  Tuple *t = dict_find(it, MESSAGE_KEY_Status);
  if (t && t->type == TUPLE_CSTRING) {
    strncpy(s_status, t->value->cstring, sizeof(s_status) - 1);
    s_status[sizeof(s_status) - 1] = '\0';
    s_conn = CONN_OK;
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

/* ---------- Rückmeldung ---------- */

static void prv_flash_end(void *ctx) {
  s_flash_timer = NULL;
  s_flash = -1;
  layer_mark_dirty(s_canvas);
}

/* Zeigt die Aktion an und lässt die passende Tastenbeschriftung kurz aufleuchten. */
static void prv_feedback(const char *what, int button) {
  strncpy(s_last, what, sizeof(s_last) - 1);
  s_last[sizeof(s_last) - 1] = '\0';
  s_flash = button;
  if (s_flash_timer) app_timer_cancel(s_flash_timer);
  s_flash_timer = app_timer_register(FLASH_MS, prv_flash_end, NULL);
  layer_mark_dirty(s_canvas);
}

/* ---------- Aktionen ---------- */

static void prv_page(bool next, int button) {
  prv_enqueue(next ? CMD_NEXT : CMD_PREV, 0);
  prv_feedback(next ? "weiter" : "zurück", button);
}

static void prv_key(uint8_t key, int button) {
  static const char *names[] = { "hoch", "runter", "links", "rechts", "OK" };
  prv_enqueue(CMD_KEY, key);
  prv_feedback(names[key], button);
}

static void prv_system(uint8_t which, int button) {
  static const char *names[] = { "Zurück", "Home", "Letzte Apps" };
  prv_enqueue(CMD_SYSTEM, which);
  prv_feedback(names[which], button);
}

static void prv_click_config(void *ctx);

static void prv_set_mode(Mode m) {
  if (s_mode == MODE_MOUSE && m != MODE_MOUSE) prv_enqueue(CMD_MOUSE_OFF, 0);
  if (m == MODE_MOUSE && s_mode != MODE_MOUSE) {
    prv_enqueue(CMD_MOUSE_ON, 0);
    prv_enqueue(CMD_SPEED, s_speed);
  }
  s_mode = m;
  persist_write_int(PERSIST_MODE, m);
  s_acc_dx = s_acc_dy = 0;
  s_last[0] = '\0';
  vibes_short_pulse();
  window_set_click_config_provider(s_window, prv_click_config);
  layer_mark_dirty(s_canvas);
}

static void prv_cycle_speed(void) {
  s_speed = (s_speed + 1) % SPEED_COUNT;
  persist_write_int(PERSIST_SPEED, s_speed);
  prv_enqueue(CMD_SPEED, s_speed);
  vibes_short_pulse();
  char buf[24];
  snprintf(buf, sizeof(buf), "Tempo: %s", SPEED_NAMES[s_speed]);
  prv_feedback(buf, BUTTON_ID_SELECT);
}

/* ---------- Tasten ---------- */

static void prv_up(ClickRecognizerRef r, void *ctx) {
  switch (s_mode) {
    case MODE_READ: prv_page(false, BUTTON_ID_UP); break;
    case MODE_ARROWS: prv_key(KEY_UP, BUTTON_ID_UP); break;
    case MODE_SYSTEM: prv_system(SYS_BACK, BUTTON_ID_UP); break;
    case MODE_MOUSE: prv_enqueue(CMD_SCROLL, 0); prv_feedback("scrollen", BUTTON_ID_UP); break;
  }
}

static void prv_down(ClickRecognizerRef r, void *ctx) {
  switch (s_mode) {
    case MODE_READ: prv_page(true, BUTTON_ID_DOWN); break;
    case MODE_ARROWS: prv_key(KEY_DOWN, BUTTON_ID_DOWN); break;
    case MODE_SYSTEM: prv_system(SYS_RECENTS, BUTTON_ID_DOWN); break;
    case MODE_MOUSE: prv_enqueue(CMD_SCROLL, 1); prv_feedback("scrollen", BUTTON_ID_DOWN); break;
  }
}

static void prv_up_long(ClickRecognizerRef r, void *ctx) {
  prv_key(KEY_LEFT, BUTTON_ID_UP);
}

static void prv_down_long(ClickRecognizerRef r, void *ctx) {
  prv_key(KEY_RIGHT, BUTTON_ID_DOWN);
}

static void prv_select(ClickRecognizerRef r, void *ctx) {
  switch (s_mode) {
    case MODE_READ: prv_page(true, BUTTON_ID_SELECT); break;
    case MODE_ARROWS: prv_key(KEY_OK, BUTTON_ID_SELECT); break;
    case MODE_SYSTEM: prv_system(SYS_HOME, BUTTON_ID_SELECT); break;
    case MODE_MOUSE: prv_enqueue(CMD_CLICK, 0); prv_feedback("Klick", BUTTON_ID_SELECT); break;
  }
}

static void prv_select_double(ClickRecognizerRef r, void *ctx) {
  prv_cycle_speed();
}

static void prv_select_long(ClickRecognizerRef r, void *ctx) {
  prv_set_mode((Mode)((s_mode + 1) % MODE_COUNT));
}

static void prv_click_config(void *ctx) {
  if (s_mode == MODE_MOUSE) {
    window_single_repeating_click_subscribe(BUTTON_ID_UP, 150, prv_up);
    window_single_repeating_click_subscribe(BUTTON_ID_DOWN, 150, prv_down);
    /* Doppelklick wechselt das Tempo; ein Einzelklick wartet dafür kurz ab. */
    window_multi_click_subscribe(BUTTON_ID_SELECT, 2, 2, 250, true, prv_select_double);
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
        if (tap) prv_page(s_touch_start.x >= b.size.w / 2, -1);
        else if (dx <= -SWIPE_MIN_PX) prv_page(true, -1);   /* nach links wischen = umblättern wie im Buch */
        else if (dx >= SWIPE_MIN_PX) prv_page(false, -1);
      } else if (s_mode == MODE_ARROWS) {
        if (tap) {
          prv_key(KEY_OK, -1);
        } else if (abs(dx) >= abs(dy)) {
          if (abs(dx) >= SWIPE_MIN_PX) prv_key(dx > 0 ? KEY_RIGHT : KEY_LEFT, -1);
        } else if (abs(dy) >= SWIPE_MIN_PX) {
          prv_key(dy > 0 ? KEY_DOWN : KEY_UP, -1);
        }
      } else if (s_mode == MODE_SYSTEM) {
        if (tap) prv_system(SYS_HOME, -1);
        else if (dx >= SWIPE_MIN_PX && abs(dx) >= abs(dy)) prv_system(SYS_BACK, -1);   /* wie die Zurück-Geste */
        else if (dy <= -SWIPE_MIN_PX && abs(dy) > abs(dx)) prv_system(SYS_RECENTS, -1);
      } else if (tap) {
        bool long_press = prv_now_ms() - s_touch_start_ms >= LONG_TAP_MS;
        prv_enqueue(long_press ? CMD_LONGCLICK : CMD_CLICK, 0);
        prv_feedback(long_press ? "langer Druck" : "Klick", -1);
      }
      break;
    }

    default:
      break;
  }
}
#endif

/* ---------- Zeichnen ---------- */

static GColor prv_mode_color(void) {
#if defined(PBL_COLOR)
  switch (s_mode) {
    case MODE_ARROWS: return GColorCobaltBlue;
    case MODE_SYSTEM: return GColorImperialPurple;
    case MODE_MOUSE: return GColorIslamicGreen;
    default: return GColorJazzberryJam;
  }
#else
  return GColorBlack;
#endif
}

/* Gefülltes Vieleck; Punkte relativ zu (cx, cy) in Einheiten von s/16. */
static void prv_poly(GContext *ctx, const int8_t (*pts)[2], int n, int cx, int cy, int s) {
  GPoint p[12];
  if (n > 12) n = 12;
  for (int i = 0; i < n; i++) {
    p[i] = GPoint(cx + pts[i][0] * s / 16, cy + pts[i][1] * s / 16);
  }
  GPathInfo info = { .num_points = (uint32_t)n, .points = p };
  GPath *path = gpath_create(&info);
  gpath_draw_filled(ctx, path);
  gpath_destroy(path);
}

/* Großes Symbol für den aktuellen Modus, s = halbe Kantenlänge. */
static void prv_draw_mode_icon(GContext *ctx, int cx, int cy, int s) {
  graphics_context_set_fill_color(ctx, prv_mode_color());
  graphics_context_set_stroke_color(ctx, GColorWhite);

  if (s_mode == MODE_READ) {
    /* Aufgeschlagenes Buch: zwei Seiten, Mittelfalz, Textzeilen */
    graphics_fill_rect(ctx, GRect(cx - s, cy - s * 3 / 4, s - 2, s * 3 / 2), 4, GCornersLeft);
    graphics_fill_rect(ctx, GRect(cx + 2, cy - s * 3 / 4, s - 2, s * 3 / 2), 4, GCornersRight);
    graphics_context_set_stroke_width(ctx, 2);
    for (int i = 0; i < 3; i++) {
      int y = cy - s / 3 + i * s / 3;
      graphics_draw_line(ctx, GPoint(cx - s + s / 4, y), GPoint(cx - s / 4, y));
      graphics_draw_line(ctx, GPoint(cx + s / 4, y), GPoint(cx + s - s / 4, y));
    }
    graphics_context_set_stroke_width(ctx, 1);
  } else if (s_mode == MODE_SYSTEM) {
    /* Die drei Android-Tasten: ‹  ○  ▢ auf einer Leiste */
    graphics_fill_rect(ctx, GRect(cx - s, cy - s / 2, 2 * s, s), 6, GCornersAll);
    graphics_context_set_stroke_color(ctx, GColorWhite);
    graphics_context_set_stroke_width(ctx, 2);
    int u = s * 2 / 3;
    int r = s / 5 + 1;
    graphics_draw_line(ctx, GPoint(cx - u + r / 2, cy - r), GPoint(cx - u - r / 2, cy));
    graphics_draw_line(ctx, GPoint(cx - u - r / 2, cy), GPoint(cx - u + r / 2, cy + r));
    graphics_draw_circle(ctx, GPoint(cx, cy), r);
    graphics_draw_rect(ctx, GRect(cx + u - r, cy - r, 2 * r, 2 * r));
    graphics_context_set_stroke_width(ctx, 1);
  } else if (s_mode == MODE_ARROWS) {
    /* Steuerkreuz */
    int a = s / 3;
    graphics_fill_rect(ctx, GRect(cx - a, cy - s, 2 * a, 2 * s), 4, GCornersAll);
    graphics_fill_rect(ctx, GRect(cx - s, cy - a, 2 * s, 2 * a), 4, GCornersAll);
    graphics_context_set_fill_color(ctx, GColorWhite);
    static const int8_t up[][2] = { { 0, -14 }, { 4, -9 }, { -4, -9 } };
    static const int8_t down[][2] = { { 0, 14 }, { -4, 9 }, { 4, 9 } };
    static const int8_t left[][2] = { { -14, 0 }, { -9, -4 }, { -9, 4 } };
    static const int8_t right[][2] = { { 14, 0 }, { 9, 4 }, { 9, -4 } };
    prv_poly(ctx, up, 3, cx, cy, s);
    prv_poly(ctx, down, 3, cx, cy, s);
    prv_poly(ctx, left, 3, cx, cy, s);
    prv_poly(ctx, right, 3, cx, cy, s);
    graphics_fill_circle(ctx, GPoint(cx, cy), s / 6);
  } else {
    /* Mauszeiger */
    static const int8_t arrow[][2] = {
      { -9, -15 }, { -9, 9 }, { -3, 4 }, { 1, 13 }, { 5, 11 }, { 1, 2 }, { 8, 2 },
    };
    prv_poly(ctx, arrow, 7, cx, cy, s);
  }
}

/* Beschriftung neben einer Taste: Fähnchen am rechten Rand, optional mit Unterzeile. */
static void prv_draw_pill(GContext *ctx, GRect b, int cy, const char *label, const char *sub, bool flash) {
  GFont f = fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD);
  GFont fs = fonts_get_system_font(FONT_KEY_GOTHIC_14);
  GSize ls = graphics_text_layout_get_content_size(label, f, GRect(0, 0, 120, 30),
                                                   GTextOverflowModeTrailingEllipsis, GTextAlignmentRight);
  GSize ss = GSize(0, 0);
  if (sub) {
    ss = graphics_text_layout_get_content_size(sub, fs, GRect(0, 0, 120, 40),
                                               GTextOverflowModeWordWrap, GTextAlignmentRight);
  }
  int w = (ls.w > ss.w ? ls.w : ss.w) + 14;
  int h = 22 + (sub ? ss.h + 1 : 0);
  GRect r = GRect(b.size.w - w, cy - h / 2, w, h);

#if defined(PBL_COLOR)
  GColor bg = flash ? GColorBlack : prv_mode_color();
  GColor fg = GColorWhite;
#else
  GColor bg = flash ? GColorWhite : GColorBlack;
  GColor fg = flash ? GColorBlack : GColorWhite;
#endif
  graphics_context_set_fill_color(ctx, bg);
  graphics_fill_rect(ctx, r, 8, GCornersLeft);
#if !defined(PBL_COLOR)
  if (flash) {
    graphics_context_set_stroke_color(ctx, GColorBlack);
    graphics_draw_round_rect(ctx, r, 8);
  }
#endif
  graphics_context_set_text_color(ctx, fg);
  graphics_draw_text(ctx, label, f, GRect(r.origin.x, r.origin.y - 1, w - 7, 22),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentRight, NULL);
  if (sub) {
    graphics_draw_text(ctx, sub, fs, GRect(r.origin.x, r.origin.y + 19, w - 7, ss.h + 2),
                       GTextOverflowModeWordWrap, GTextAlignmentRight, NULL);
  }
}

static void prv_draw(Layer *layer, GContext *ctx) {
  GRect b = layer_get_bounds(layer);
  int W = b.size.w, H = b.size.h;
  bool narrow = W < 180;
  static const char *titles[] = { "Lesen", "Pfeile", "Android", "Maus" };

  /* Hintergrund */
  graphics_context_set_fill_color(ctx, GColorWhite);
  graphics_fill_rect(ctx, b, 0, GCornerNone);

  /* Kopfzeile: Modus links, Uhrzeit rechts */
  int head = narrow ? 28 : 34;
  graphics_context_set_fill_color(ctx, prv_mode_color());
  graphics_fill_rect(ctx, GRect(0, 0, W, head), 0, GCornerNone);
  GFont hf = fonts_get_system_font(narrow ? FONT_KEY_GOTHIC_18_BOLD : FONT_KEY_GOTHIC_24_BOLD);
  graphics_context_set_text_color(ctx, GColorWhite);
  graphics_draw_text(ctx, titles[s_mode], hf, GRect(8, narrow ? 3 : 2, W / 2, head),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
  graphics_draw_text(ctx, s_time, hf, GRect(W / 2, narrow ? 3 : 2, W / 2 - 8, head),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentRight, NULL);

  /* Punkte: welcher Modus von wie vielen */
  for (int i = 0; i < MODE_COUNT; i++) {
    GPoint p = GPoint(11 + i * 10, head + 9);
    if (i == (int)s_mode) {
      graphics_context_set_fill_color(ctx, prv_mode_color());
      graphics_fill_circle(ctx, p, 3);
    } else {
      graphics_context_set_stroke_color(ctx, PBL_IF_COLOR_ELSE(GColorLightGray, GColorBlack));
      graphics_draw_circle(ctx, p, 2);
    }
  }

  /* Fußzeile: Verbindungspunkt + Status */
  int foot = narrow ? 20 : 24;
  int fy = H - foot;
  graphics_context_set_stroke_color(ctx, PBL_IF_COLOR_ELSE(GColorLightGray, GColorBlack));
  graphics_draw_line(ctx, GPoint(0, fy), GPoint(W, fy));
#if defined(PBL_COLOR)
  GColor dot = s_conn == CONN_OK ? GColorIslamicGreen : (s_conn == CONN_ERROR ? GColorRed : GColorChromeYellow);
  graphics_context_set_fill_color(ctx, dot);
  graphics_fill_circle(ctx, GPoint(10, fy + foot / 2), 4);
#else
  graphics_context_set_fill_color(ctx, GColorBlack);
  graphics_context_set_stroke_color(ctx, GColorBlack);
  if (s_conn == CONN_OK) graphics_fill_circle(ctx, GPoint(10, fy + foot / 2), 4);
  else graphics_draw_circle(ctx, GPoint(10, fy + foot / 2), 4);
#endif
  graphics_context_set_text_color(ctx, PBL_IF_COLOR_ELSE(GColorDarkGray, GColorBlack));
  graphics_draw_text(ctx, s_status, fonts_get_system_font(FONT_KEY_GOTHIC_14),
                     GRect(20, fy + (narrow ? 1 : 3), W - 24, 18),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);

  /* Tastenbeschriftungen rechts, auf Höhe der Tasten */
  const char *up = "", *sel = "", *down = "", *up_sub = NULL, *sel_sub = "lang: Modus", *down_sub = NULL;
  switch (s_mode) {
    case MODE_READ:
      up = "zurück"; sel = "weiter"; down = "weiter";
      break;
    case MODE_ARROWS:
      up = "hoch"; sel = "OK"; down = "runter";
      up_sub = "lang: links"; down_sub = "lang: rechts";
      break;
    case MODE_SYSTEM:
      up = "Zurück"; sel = "Home"; down = narrow ? "Letzte" : "Letzte Apps";
      break;
    case MODE_MOUSE:
      up = "scrollen"; sel = "Klick"; down = "scrollen";
      sel_sub = "2x: Tempo";
      break;
  }
  /* Schmale Uhren: kein Hinweis unter „Select“, sonst überlappen die Fähnchen. */
  if (narrow) sel_sub = NULL;
  int y_up = head + (narrow ? 24 : 32);
  int y_sel = (head + fy) / 2 + 4;
  int y_down = fy - (narrow ? 24 : 32);
  prv_draw_pill(ctx, b, y_up, up, up_sub, s_flash == BUTTON_ID_UP);
  prv_draw_pill(ctx, b, y_sel, sel, sel_sub, s_flash == BUTTON_ID_SELECT);
  prv_draw_pill(ctx, b, y_down, down, down_sub, s_flash == BUTTON_ID_DOWN);

  /* Symbol und letzte Aktion links */
  int area_w = W - (narrow ? 70 : 92);
  int icon_s = narrow ? 18 : 26;
  int icon_cy = (head + fy) / 2 - (narrow ? 8 : 12);
  prv_draw_mode_icon(ctx, area_w / 2 + 2, icon_cy, icon_s);

  const char *line = s_last;
  static char speed_line[24];
  if (s_mode == MODE_MOUSE && s_last[0] == '\0') {
    snprintf(speed_line, sizeof(speed_line), "%s", SPEED_NAMES[s_speed]);
    line = speed_line;
  }
  graphics_context_set_text_color(ctx, GColorBlack);
  graphics_draw_text(ctx, line, fonts_get_system_font(narrow ? FONT_KEY_GOTHIC_14_BOLD : FONT_KEY_GOTHIC_18_BOLD),
                     GRect(0, icon_cy + icon_s + 2, area_w + 4, 22),
                     GTextOverflowModeTrailingEllipsis, GTextAlignmentCenter, NULL);

  /* Im Maus-Modus: Tempo als drei Balken über dem Symbol */
  if (s_mode == MODE_MOUSE) {
    int bx = area_w / 2 + 2 - 13;
    int by = icon_cy - icon_s - 4;
    for (int i = 0; i < SPEED_COUNT; i++) {
      GRect bar = GRect(bx + i * 9, by - 6 - i * 3, 7, 6 + i * 3);
      if (i <= s_speed) {
        graphics_context_set_fill_color(ctx, prv_mode_color());
        graphics_fill_rect(ctx, bar, 1, GCornersAll);
      } else {
        graphics_context_set_stroke_color(ctx, PBL_IF_COLOR_ELSE(GColorLightGray, GColorBlack));
        graphics_draw_rect(ctx, bar);
      }
    }
  }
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
  if (persist_exists(PERSIST_MODE)) {
    int m = persist_read_int(PERSIST_MODE);
    if (m >= 0 && m < MODE_COUNT) s_mode = (Mode)m;
  }
  if (persist_exists(PERSIST_SPEED)) {
    int sp = persist_read_int(PERSIST_SPEED);
    if (sp >= 0 && sp < SPEED_COUNT) s_speed = sp;
  }
#ifdef SHOT_MODE
  s_mode = (Mode)(SHOT_MODE < MODE_COUNT ? SHOT_MODE : 0);
  s_conn = CONN_OK;
  strncpy(s_status, "Verbunden", sizeof(s_status) - 1);
  {
    static const char *demo[] = { "weiter", "rechts", "Home", "" };
    strncpy(s_last, demo[s_mode], sizeof(s_last) - 1);
  }
#endif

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
  if (s_mode == MODE_MOUSE) {
    prv_enqueue(CMD_MOUSE_ON, 0);
    prv_enqueue(CMD_SPEED, s_speed);
  }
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
