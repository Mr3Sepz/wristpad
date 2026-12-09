# Wristpad

Mit der Pebble auf dem Android-Handy **umblättern** (z. B. in Readest) und **Pfeiltasten drücken**.
Du brauchst nur eine Uhren-App und eine Handy-App, sonst nichts: kein Root, kein Computer, kein ADB.

> **Status: Prototyp.** Er baut fehlerfrei, ist aber noch nicht auf echter Hardware getestet.

## Download

Im [neuesten Release](https://github.com/Mr3Sepz/wristpad/releases) liegen:

- `Wristpad-vX.Y.Z.apk` für das Handy
- `Wristpad-vX.Y.Z.pbw` für die Uhr (Pebble Time 2, Pebble 2 Duo, Pebble 2, Pebble Time)

## Einrichtung (ca. 2 Minuten)

1. **Handy-App installieren.** Warnt Play Protect, tippe auf „Weitere Details“ → „Trotzdem installieren“.
2. **Wristpad öffnen** und den Schritten in der App folgen:
   - **Bedienungshilfe einschalten.** Ist Wristpad dort ausgegraut, ist das ein Android-Schutz für Apps, die nicht aus einem App-Store kommen. Die App zeigt dir den Weg: einmal versuchen einzuschalten, dann *App-Info → ⋮ → Eingeschränkte Einstellungen zulassen*, danach erneut einschalten.
3. **Uhren-App installieren:** die `.pbw` auf dem Handy öffnen, dann mit der Pebble-App installieren.
4. **Wristpad auf der Uhr starten.** Unten sollte „Verbunden: …“ stehen.

> **Tipp:** Installierst du die APK über [Obtainium](https://obtainium.imranr.dev/) direkt aus diesem Repo, entfällt Schritt 2b in der Regel. Android behandelt Installationen über App-Store-Schnittstellen nicht als „eingeschränkt“. Updates kommen dann ebenfalls automatisch.

## Bedienung (Uhr)

| | Lesen | Pfeile |
|---|---|---|
| Up | zurück | hoch (lang: links) |
| Down | weiter | runter (lang: rechts) |
| Select | weiter | OK |
| Select lang | → Pfeile | → Lesen |
| Touch-Tap | rechts = weiter, links = zurück | OK |
| Touch-Wischen | nach links = weiter | Pfeil in Wischrichtung |

In der Handy-App stellst du ein, wie im Modus „Lesen“ umgeblättert wird:

- **An den Rand tippen:** funktioniert in fast jeder Lese-App (Standard)
- **Wischen**
- **Pfeiltasten links/rechts:** ab Android 13; nützlich für Apps und DeX-Fenster, die auf Tastatur reagieren

## Wie es funktioniert

```
Pebble (watch/)                    Handy (android/)
──────────────                     ─────────────────────────────────────
Tasten / Touch                     ControlService (Bedienungshilfe)
  → AppMessage {Cmd, Arg}  ─────▶    ├─ PebbleLink: empfängt per PebbleKit Classic
                                     ├─ dispatchGesture: Tippen / Wischen
                                     └─ performGlobalAction(DPAD_*): Pfeiltasten
```

Die Handy-App besteht praktisch nur aus einer Bedienungshilfe. Unter Android ist das der einzige Weg ohne Root oder ADB, um in anderen Apps Eingaben auszulösen. Seit Android 13 dürfen Bedienungshilfen auch Steuerkreuz-Tasten senden (`GLOBAL_ACTION_DPAD_*`). Darüber laufen die Pfeiltasten. Wristpad hat keine weiteren Berechtigungen und kein Internet.

## Bauen

Jeder Push auf `main` baut beides per GitHub Action. Hat sich `versionName` in `android/app/build.gradle.kts` geändert, legt die Action automatisch einen Release an.

Lokal:

```sh
cd watch && pebble build
cd android && ./gradlew assembleDebug
```

## Bekannte Risiken

1. **Verbindung zur Pebble-App:** Wristpad nutzt PebbleKit Classic. Bleibt auf der Uhr „Suche Handy …“ bzw. „Handy antwortet nicht“ stehen, liegt das Problem hier. Prüfe dann in der Pebble-App die Berechtigungen der Wristpad-Uhren-App.
2. **Pfeiltasten in Readest:** Ob Readest auf die Steuerkreuz-Tasten reagiert, ist noch ungetestet. Notfalls „An den Rand tippen“ nehmen.

## Ideen für später

- Maus für DeX über einen eingeblendeten Zeiger (geht ebenfalls nur mit Bedienungshilfe)
- Profile je App automatisch wählen
- Blättern per Handgelenk-Flick
