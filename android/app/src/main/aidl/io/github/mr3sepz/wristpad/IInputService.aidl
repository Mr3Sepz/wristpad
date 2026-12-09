package io.github.mr3sepz.wristpad;

// Läuft über Shizuku im Shell-Prozess (Rechte wie "adb shell").
interface IInputService {
    // Von Shizuku reservierter Code zum Beenden des Dienstes.
    void destroy() = 16777114;

    // Liefert eine kurze Statuszeile, z. B. "uid=2000".
    String status() = 1;

    // Virtuelle HID-Maus über /dev/uhid. Legt das Gerät bei Bedarf an.
    boolean mouseMove(int dx, int dy) = 2;
    boolean mouseButtons(int mask) = 3;
    boolean mouseWheel(int amount) = 4;

    // Virtuelle HID-Tastatur: Taste mit HID-Usage-Code drücken und loslassen.
    boolean keyTap(int hidUsage) = 5;

    // Android-Taste (KeyEvent.KEYCODE_*) über das InputManager-API einspeisen.
    boolean androidKey(int keyCode) = 6;

    // Virtuelle Geräte wieder entfernen.
    void release() = 7;
}
