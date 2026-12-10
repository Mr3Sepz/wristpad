package io.github.mr3sepz.wristpad

import java.util.UUID

/** Gemeinsame Konstanten mit der Uhren-App (watch/src/c/main.c, watch/package.json). */
object Protocol {
    val WATCH_UUID: UUID = UUID.fromString("03741a27-dd0a-4510-819c-6032be567d49")

    // messageKeys aus package.json
    const val KEY_CMD = 0
    const val KEY_ARG = 1
    const val KEY_STATUS = 3
    const val KEY_DX = 4
    const val KEY_DY = 5

    // Befehle Uhr -> Handy
    const val CMD_HELLO = 0
    const val CMD_NEXT = 1
    const val CMD_PREV = 2
    const val CMD_MOVE = 3        // Dx, Dy in Uhr-Pixeln
    const val CMD_CLICK = 4
    const val CMD_LONGCLICK = 5
    const val CMD_SCROLL = 6      // Arg: 0 = hoch, 1 = runter
    const val CMD_KEY = 7         // Arg: eine der KEY_*-Konstanten
    const val CMD_MOUSE_ON = 8
    const val CMD_MOUSE_OFF = 9
    const val CMD_SPEED = 10      // Arg: 0 = präzise, 1 = normal, 2 = schnell
    const val CMD_SYSTEM = 11     // Arg: SYS_*

    // Argumente für CMD_SYSTEM: die drei Android-Tasten
    const val SYS_BACK = 0
    const val SYS_HOME = 1
    const val SYS_RECENTS = 2

    // Argumente für CMD_KEY
    const val KEY_UP = 0
    const val KEY_DOWN = 1
    const val KEY_LEFT = 2
    const val KEY_RIGHT = 3
    const val KEY_OK = 4

    val SPEED_NAMES = arrayOf("präzise", "normal", "schnell")
}
