package io.github.mr3sepz.wristpad

import java.util.UUID

/** Gemeinsame Konstanten mit der Uhren-App (watch/src/c/main.c, watch/package.json). */
object Protocol {
    val WATCH_UUID: UUID = UUID.fromString("03741a27-dd0a-4510-819c-6032be567d49")

    // messageKeys aus package.json
    const val KEY_CMD = 0
    const val KEY_DX = 1
    const val KEY_DY = 2
    const val KEY_STATUS = 3

    // Befehle Uhr -> Handy
    const val CMD_HELLO = 0
    const val CMD_NEXT = 1
    const val CMD_PREV = 2
    const val CMD_MOVE = 3
    const val CMD_CLICK = 4
    const val CMD_RCLICK = 5
    const val CMD_SCROLL = 6
}

/** HID-Usage-Codes (USB HID Usage Tables, Keyboard Page 0x07). */
object Hid {
    const val RIGHT = 0x4F
    const val LEFT = 0x50
    const val DOWN = 0x51
    const val UP = 0x52
    const val PAGE_UP = 0x4B
    const val PAGE_DOWN = 0x4E
    const val SPACE = 0x2C

    const val BTN_LEFT = 0x01
    const val BTN_RIGHT = 0x02
}
