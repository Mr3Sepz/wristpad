# Wristpad

Mit der Pebble auf dem Android-Handy **umblättern** (z. B. in Readest), **Pfeiltasten drücken** und einen **Zeiger steuern** – auch in Samsung DeX.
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

Oben rechts zeigt die Uhren-App die aktuelle Uhrzeit, rechts stehen neben jeder Taste ihre Funktion, unten der Verbindungsstatus. **Select lang** schaltet weiter: Lesen → Pfeile → Android → Maus (Maus nur bei Uhren mit Touchscreen).

| | Lesen | Pfeile | Android | Maus |
|---|---|---|---|---|
| Up | zurück | hoch (lang: links) | Zurück | scrollen hoch (halten = wiederholen) |
| Down | weiter | runter (lang: rechts) | Letzte Apps | scrollen runter |
| Select | weiter | OK | Home | Klick (doppelt: Tempo präzise/normal/schnell) |
| Touch-Tap | rechts = weiter, links = zurück | OK | Home | Klick (halten = langer Druck) |
| Touch-Ziehen | nach links wischen = weiter | Pfeil in Wischrichtung | nach rechts = Zurück, nach oben = Letzte Apps | Zeiger bewegen |

**Zur Maus:** Es gibt zwei Wege, einstellbar in der Handy-App:

- **Eigener Zeiger** (Standard): Wristpad blendet einen eigenen Zeiger ein; ein Klick ist ein kurzer Tipp an der Zeigerspitze (kein Hover, kein Rechtsklick, dafür langer Druck). Mit DeX erscheint er auf dem Monitor (ab Android 14 über `attachAccessibilityOverlayToDisplay`, sonst über ein Overlay-Fenster). Die App zeigt unter „Diagnose“, welche Bildschirme sie sieht und welcher Weg geklappt hat.
- **Echter DeX-Mauszeiger (experimentell):** DeX kann den Handybildschirm als Touchpad nutzen. Wristpad legt dann einen virtuellen Finger auf dieses Touchpad und bewegt ihn wie deinen Finger auf der Uhr. Damit steuerst du den echten DeX-Zeiger mit Hover; Halten auf der Uhr ist ein Rechtsklick, Up/Down scrollen mit zwei Fingern.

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
                                     ├─ dispatchGesture: Tippen / Wischen / Klick am Zeiger
                                     ├─ performGlobalAction(DPAD_*): Pfeiltasten
                                     ├─ performGlobalAction(BACK/HOME/RECENTS): Android-Tasten
                                     └─ Cursor: Overlay-Zeiger, auch auf DeX-Bildschirm
```

Die Handy-App besteht praktisch nur aus einer Bedienungshilfe. Unter Android ist das der einzige Weg ohne Root oder ADB, um in anderen Apps Eingaben auszulösen. Seit Android 13 dürfen Bedienungshilfen auch Steuerkreuz-Tasten senden (`GLOBAL_ACTION_DPAD_*`). Darüber laufen die Pfeiltasten. Wristpad hat keine weiteren Berechtigungen und kein Internet.

## Store-Eintrag

Texte, Icons, Banner und Screenshots für den Pebble Appstore liegen in [`store/`](store/README.md). Icons erzeugt `tools/make_icons.py`, Screenshots die Action „Store-Screenshots“ im Emulator.

## Signatur

Alle Builds ab 0.4.1 sind mit dem festen Schlüssel `android/wristpad.keystore` signiert, damit Updates sich über die alte Version installieren lassen. Der Schlüssel ist bewusst öffentlich (Hobbyprojekt). Vor einer Store-Veröffentlichung sollte ein geheimer Schlüssel per GitHub-Secrets übergeben werden (siehe `android/app/build.gradle.kts`).

SHA-256 des Zertifikats: `F6:B8:72:C7:F1:03:B4:8C:FA:84:14:CE:12:05:0F:75:C1:D2:DC:FD:FD:8D:51:18:28:A7:63:03:C4:E0:61:48`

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
3. **Zeiger auf dem DeX-Bildschirm:** Overlay und Klicks auf einem zweiten Bildschirm sind ungetestet. Klappt es nicht, weicht Wristpad auf den Handybildschirm aus, und die Uhr zeigt „Zeiger auf dem Handy“.
4. **Latenz:** Die Uhr fasst Bewegungen zusammen, während eine Nachricht unterwegs ist. Bei langsamem Bluetooth springt der Zeiger deshalb in größeren Schritten.

## Ideen für später

- Ziehen/Markieren mit dem Zeiger (Finger halten und bewegen)
- Profile je App automatisch wählen
- Blättern per Handgelenk-Flick
