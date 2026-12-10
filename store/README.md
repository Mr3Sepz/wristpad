# Store-Eintrag (Pebble Appstore)

Alles, was für das Listing unter apps.repebble.com gebraucht wird.
Die Grafiken erzeugt `tools/make_icons.py`, die Screenshots die Action „Store-Screenshots“.

## Felder

| Feld | Wert |
|---|---|
| App name | Wristpad |
| Category | Remotes |
| Website / Source code | https://github.com/Mr3Sepz/wristpad |
| Companion app | Wristpad (Android), Icon: `companion-icon-144.png` |
| Small icon (80×80) | `icon-80.png` |
| Large icon (144×144) | `icon-144.png` |
| Banner (720×320) | `banner-720x320.png` |
| Screenshots | `screenshots/<plattform>-<modus>.png` |

> **Hinweis zur Companion-App:** Der Store erwartet dafür eine Play-Store-URL. Solange es die App nur auf GitHub gibt, steht der Link in der Beschreibung.

## Description (English)

**Turn pages, press arrow keys, use Back/Home/Recents and move a pointer on your Android phone – right from your wrist.**

Wristpad turns your Pebble into a small remote for your phone. Read e-books in Readest (or any other reading app) without touching the screen, navigate apps with arrow keys, or steer a pointer on your phone or Samsung DeX.

**Four modes** (long-press Select to switch):

- **Read** – Up goes back, Down and Select turn the page. On a Pebble Time 2 you can also tap the left or right half of the screen or swipe.
- **Arrows** – Up/Down for up/down, long-press for left/right, Select for OK. Swipe on the touchscreen to send an arrow in that direction.
- **Android** – the three navigation buttons: Up = Back, Select = Home, Down = Recent apps.
- **Mouse** (touchscreen watches) – drag your finger to move a pointer, tap to click, hold for a long press, Up/Down to scroll. Double-click Select to switch speed: precise, normal, fast.

**You need the free Wristpad companion app for Android** (no root, no computer, no ADB):
https://github.com/Mr3Sepz/wristpad/releases

The Android app works as an accessibility service: it taps the screen edge, swipes or sends arrow keys only when you press a button on your watch. It does not read screen content and has no internet access. Arrow keys need Android 13 or newer, the pointer on an external display (DeX) Android 11 or newer.

Open source – feedback and ideas welcome on GitHub.

## Beschreibung (Deutsch)

**Umblättern, Pfeiltasten drücken und einen Zeiger steuern – auf dem Android-Handy, direkt vom Handgelenk.**

Wristpad macht die Pebble zur kleinen Fernbedienung fürs Handy. E-Books in Readest (oder jeder anderen Lese-App) lesen, ohne den Bildschirm anzufassen, Apps mit Pfeiltasten bedienen oder einen Zeiger auf dem Handy oder in Samsung DeX bewegen.

**Vier Modi** (Select lang drücken zum Wechseln):

- **Lesen** – Up blättert zurück, Down und Select blättern weiter. Auf der Pebble Time 2 geht das auch per Tippen auf die linke oder rechte Bildschirmhälfte oder per Wischen.
- **Pfeile** – Up/Down für hoch/runter, lang gedrückt links/rechts, Select für OK. Auf dem Touchscreen in eine Richtung wischen.
- **Android** – die drei Navigationstasten: Up = Zurück, Select = Startseite, Down = Letzte Apps.
- **Maus** (Uhren mit Touchscreen) – Finger ziehen bewegt den Zeiger, Tippen klickt, Halten ist ein langer Druck, Up/Down scrollen. Doppelklick auf Select wechselt das Tempo: präzise, normal, schnell.

**Dazu brauchst du die kostenlose Wristpad-App für Android** (kein Root, kein Computer, kein ADB):
https://github.com/Mr3Sepz/wristpad/releases

Die Android-App arbeitet als Bedienungshilfe: Sie tippt an den Bildschirmrand, wischt oder sendet Pfeiltasten – nur wenn du auf der Uhr eine Taste drückst. Sie liest keine Bildschirminhalte und hat keinen Internetzugriff. Pfeiltasten brauchen Android 13 oder neuer, der Zeiger auf einem externen Bildschirm (DeX) Android 11 oder neuer.

Open Source – Rückmeldungen und Ideen gern auf GitHub.

## Release notes 0.5.0

- New mode „Android“: Back, Home and Recent apps from the watch

## Release notes 0.4.0

- New look with button labels, mode icons and connection indicator
- Speed switch in mouse mode (double-click Select): precise / normal / fast
- Current time in the header; mode and speed are remembered
- New app icon
