package io.github.mr3sepz.wristpad

import java.util.UUID

/** Gemeinsame Konstanten mit der Uhren-App (watch/src/c/main.c, watch/package.json). */
object Protocol {
    val WATCH_UUID: UUID = UUID.fromString("03741a27-dd0a-4510-819c-6032be567d49")

    // messageKeys aus package.json
    const val KEY_CMD = 0
    const val KEY_ARG = 1
    const val KEY_STATUS = 3

    // Befehle Uhr -> Handy
    const val CMD_HELLO = 0
    const val CMD_NEXT = 1
    const val CMD_PREV = 2
    const val CMD_KEY = 7   // Argument: eine der KEY_*-Konstanten

    // Argumente für CMD_KEY
    const val KEY_UP = 0
    const val KEY_DOWN = 1
    const val KEY_LEFT = 2
    const val KEY_RIGHT = 3
    const val KEY_OK = 4
}
