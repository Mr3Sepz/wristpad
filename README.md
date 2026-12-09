# Wristpad

Wristpad macht die Pebble zur Fernbedienung für das Android-Handy:

- **Lesen:** In Readest (oder jeder anderen Lese-App) mit den Uhrtasten oder per Touch umblättern.
- **Maus:** Auf der Pebble Time 2 den Touchscreen als Touchpad nutzen und so den Mauszeiger in Samsung DeX steuern.

> **Status: ungetesteter Prototyp.** Der Code wurde geschrieben, aber noch nie auf echter Hardware gebaut oder ausgeführt. Die C-Datei ist gegen einen Stub-Header syntaxgeprüft. Rechne beim ersten Build mit kleinen Fehlern.

## Aufbau

```
Pebble (watch/)                   Handy (android/)
─────────────────                 ────────────────────────────────────────
Tasten / Touch                    RemoteService (Vordergrunddienst)
  → AppMessage {Cmd, Dx, Dy} ──▶    PebbleLink (PebbleKit-Classic-Intents)
                                     │
                                     ├─ TapService (Bedienungshilfe)
                                     │    → tippt an den Bildschirmrand
                                     │
                                     └─ Shizuku → InputService (Shell-Rechte)
                                          ├─ /dev/uhid: virtuelle HID-Maus
                                          ├─ /dev/uhid: virtuelle HID-Tastatur
                                          └─ injectInputEvent: Lautstärketasten
```

**Warum zwei Wege?** Ohne ADB kann eine App nur über die Bedienungshilfe tippen. Einen Mauszeiger bewegen oder Tasten senden kann sie so nicht. Dafür braucht es Shell-Rechte, die Shizuku per Wireless Debugging liefert (kein Root). Wristpad legt dann über das Kernelmodul UHID eine echte virtuelle Maus und Tastatur an. Dasselbe Verfahren nutzt scrcpy mit `--mouse=uhid`. Android und DeX behandeln diese Geräte wie per Bluetooth angeschlossene.

**Latenz:** Die Uhr schickt immer nur eine Nachricht gleichzeitig. Mausbewegungen, die während des Sendens anfallen, werden aufsummiert und gemeinsam verschickt. So staut sich nichts auf, der Zeiger springt bei langsamem Bluetooth aber in größeren Schritten.

## Bedienung (Uhr)

| | Lesen | Maus |
|---|---|---|
| Up | zurück | scrollen ↑ (halten wiederholt) |
| Down | weiter | scrollen ↓ |
| Select | weiter | Linksklick |
| Select lang | → Maus | → Lesen |
| Touch-Tap | rechts weiter / links zurück | Linksklick (lang halten: Rechtsklick) |
| Touch-Ziehen | nach links wischen = weiter | Zeiger bewegen |

## Bauen

**Automatisch:** Repo auf GitHub pushen. Die Action unter `.github/workflows/build.yml` baut das APK und die `.pbw` und lädt beide als Artefakte hoch.

**Lokal:**

```sh
# Uhr
cd watch && pebble build && pebble install --phone <IP>    # bzw. über die Pebble-App sideloaden

# Android (JDK 17 + Android SDK)
cd android && ./gradlew assembleDebug
```

## Einrichtung am Handy

1. Wristpad-APK installieren, öffnen, **Fernbedienung starten**.
2. **Einfach (nur Blättern):** Methode „Tippen an den Rand“ wählen → Bedienungshilfe → „Wristpad Blättern“ einschalten.
3. **Voll (Tasten + Maus/DeX):** [Shizuku](https://shizuku.rikka.app/) installieren, per Wireless Debugging starten, in Wristpad „Shizuku-Berechtigung anfragen“. Shizuku muss nach jedem Neustart des Handys neu gestartet werden.
4. Uhren-App öffnen. Unten auf der Uhr sollte „Verbunden. …“ stehen.

**Testknopf:** „Test: in 3 s weiterblättern“ und dann schnell zu Readest wechseln. So prüfst du die Handyseite ohne die Uhr.

## Bekannte Risiken / zuerst prüfen

1. **Kommunikation mit der neuen Pebble-App:** Wristpad nutzt die PebbleKit-Classic-Broadcasts. Laut Core Devices funktionieren PebbleKit-Android-Apps nur „vielleicht“ (wegen der Broadcast-Einschränkungen von Android). Music Boss nutzt denselben Weg und läuft mit der Core-App. Steht auf der Uhr dauerhaft „Warte auf Handy …“, liegt es daran. Prüfe dann die Berechtigungen der Uhren-App in der Pebble-App. Plan B wäre PebbleKit Android 2, das libpebble3 mitbringt.
2. **Readest und Tasten:** Ob Readest auf Pfeiltasten oder Bild↑/↓ reagiert, ist ungetestet. „Tippen an den Rand“ funktioniert unabhängig davon.
3. **Virtuelle Tastatur:** Solange sie existiert, blendet Android die Bildschirmtastatur eventuell aus, weil es eine physische Tastatur erkennt. Abhilfe: Knopf „Virtuelle Maus/Tastatur entfernen“, oder unter Einstellungen → Physische Tastatur die Bildschirmtastatur erzwingen.
4. **Touch-Abtastrate der Time 2:** Die Abtastrate ist nicht dokumentiert. Wenn der Zeiger zu grob läuft, hilft die Empfindlichkeit in der App nur begrenzt.

## Ideen für später

- Ziehen/Markieren (Maustaste halten, Drag-Lock)
- Pro App ein Profil (Readest: Tap, DeX: Maus) automatisch wählen
- Handgelenk-Flick zum Blättern (Beschleunigungssensor)
- Präsentationsmodus (Pfeiltasten in Folien-Apps)
