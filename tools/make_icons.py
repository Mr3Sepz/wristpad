#!/usr/bin/env python3
"""
Erzeugt alle Icons und Store-Grafiken von Wristpad aus einer einzigen Vorlage.

    python3 tools/make_icons.py

Ausgabe:
    watch/resources/images/menu_icon~color.png   25x25  Launcher-Icon (Farb-Uhren)
    watch/resources/images/menu_icon~bw.png      25x25  Launcher-Icon (S/W-Uhren)
    store/icon-80.png, store/icon-144.png              Store-Icons (klein/groß)
    store/companion-icon-144.png                       Icon der Android-App fürs Listing
    store/banner-720x320.png                           Store-Banner

Das Android-Icon ist dieselbe Form als Vektor:
    android/app/src/main/res/drawable/ic_launcher_foreground.xml
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent

# Farben (an die Pebble-Palette angelehnt: JazzberryJam = #AA0055)
TOP = (200, 24, 100)
BOTTOM = (110, 8, 60)
SCREEN = (30, 27, 46)
ACCENT = (255, 85, 150)
WHITE = (255, 255, 255)


def gradient(w, h, top, bottom):
    img = Image.new("RGB", (w, h))
    px = img.load()
    for y in range(h):
        t = y / max(h - 1, 1)
        c = tuple(round(top[i] + (bottom[i] - top[i]) * t) for i in range(3))
        for x in range(w):
            px[x, y] = c
    return img


def draw_watch(d: ImageDraw.ImageDraw, ox, oy, s, body=WHITE, band=(255, 255, 255, 170),
               screen=SCREEN, chevron=ACCENT):
    """Die Uhr mit Pfeil; Koordinaten in einem 100er-Raster, skaliert mit s."""
    def r(x0, y0, x1, y1):
        return [ox + x0 * s, oy + y0 * s, ox + x1 * s, oy + y1 * s]

    d.rounded_rectangle(r(37, 11, 63, 30), radius=3 * s, fill=band)       # Armband oben
    d.rounded_rectangle(r(37, 70, 63, 89), radius=3 * s, fill=band)       # Armband unten
    d.rounded_rectangle(r(69, 43, 74, 57), radius=2 * s, fill=body)       # Seitentaste
    d.rounded_rectangle(r(28, 25, 72, 75), radius=10 * s, fill=body)      # Gehäuse
    d.rounded_rectangle(r(33, 30, 67, 70), radius=6 * s, fill=screen)     # Display
    w = max(1, round(6.5 * s))
    pts = [(ox + 44 * s, oy + 39 * s), (ox + 56 * s, oy + 50 * s), (ox + 44 * s, oy + 61 * s)]
    d.line(pts, fill=chevron, width=w, joint="curve")
    for p in (pts[0], pts[2]):                                            # runde Enden
        d.ellipse([p[0] - w / 2, p[1] - w / 2, p[0] + w / 2, p[1] + w / 2], fill=chevron)


def app_icon(size):
    """Quadratisches Icon mit abgerundetem Verlaufshintergrund (für Store/Companion)."""
    ss = 8
    big = size * ss
    bg = gradient(big, big, TOP, BOTTOM).convert("RGBA")
    mask = Image.new("L", (big, big), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, big - 1, big - 1], radius=big * 0.22, fill=255)
    icon = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    icon.paste(bg, (0, 0), mask)
    layer = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw_watch(ImageDraw.Draw(layer), 0, 0, big / 100)
    shadow = layer.split()[3].filter(ImageFilter.GaussianBlur(big * 0.02))
    dark = Image.new("RGBA", (big, big), (40, 0, 20, 0))
    dark.putalpha(shadow.point(lambda a: a * 0.45))
    icon = Image.alpha_composite(icon, dark.transform((big, big), Image.AFFINE, (1, 0, 0, 0, 1, -big * 0.015)))
    icon = Image.alpha_composite(icon, layer)
    return icon.resize((size, size), Image.LANCZOS)


def menu_icon(color: bool):
    """25x25 für den Launcher der Uhr: transparent, kräftige Kontraste, wenige Farben."""
    ss = 8
    big = 25 * ss
    layer = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    black = (0, 0, 0, 255)
    draw_watch(ImageDraw.Draw(layer), 0, 0, big / 100,
               body=black, band=black, screen=(255, 255, 255, 255),
               chevron=(170, 0, 85, 255) if color else black)
    small = layer.resize((25, 25), Image.LANCZOS)
    # Auf harte Kanten und die Pebble-Palette bringen.
    px = small.load()
    for y in range(25):
        for x in range(25):
            r, g, b, a = px[x, y]
            if a < 110:
                px[x, y] = (0, 0, 0, 0)
                continue
            if color and r > 120 and g < 90:
                px[x, y] = (170, 0, 85, 255)
            elif (r + g + b) / 3 > 140:
                px[x, y] = (255, 255, 255, 255)
            else:
                px[x, y] = (0, 0, 0, 255)
    return small


def banner():
    w, h = 720, 320
    img = gradient(w, h, TOP, BOTTOM).convert("RGBA")
    icon = app_icon(220)
    img.alpha_composite(icon, (40, 50))
    d = ImageDraw.Draw(img)
    bold = ImageFont.truetype("/usr/share/fonts/opentype/inter/Inter-Bold.otf", 76)
    reg = ImageFont.truetype("/usr/share/fonts/opentype/inter/Inter-Medium.otf", 27)
    d.text((292, 88), "Wristpad", font=bold, fill=WHITE)
    d.text((296, 186), "Turn pages, press arrow keys", font=reg, fill=(255, 225, 238))
    d.text((296, 222), "and move a pointer on Android", font=reg, fill=(255, 225, 238))
    return img.convert("RGB")


def main():
    out_watch = ROOT / "watch/resources/images"
    out_store = ROOT / "store"
    out_watch.mkdir(parents=True, exist_ok=True)
    out_store.mkdir(parents=True, exist_ok=True)

    menu_icon(True).save(out_watch / "menu_icon~color.png")
    menu_icon(False).save(out_watch / "menu_icon~bw.png")
    app_icon(80).save(out_store / "icon-80.png")
    app_icon(144).save(out_store / "icon-144.png")
    app_icon(144).save(out_store / "companion-icon-144.png")
    app_icon(512).save(out_store / "icon-512.png")
    banner().save(out_store / "banner-720x320.png")
    print("fertig")


if __name__ == "__main__":
    main()


# ---------------------------------------------------------------------------
# Android: dieselbe Form als Vektor (adaptive Icon, 108dp, sichtbare Zone 66dp)
# ---------------------------------------------------------------------------

def _rr(x0, y0, x1, y1, r, k=0.75, o=16.5):
    """Abgerundetes Rechteck im 100er-Raster als SVG-Pfad im 108er-Viewport."""
    X0, Y0, X1, Y1, R = o + x0 * k, o + y0 * k, o + x1 * k, o + y1 * k, r * k
    f = lambda v: f"{v:.2f}"
    return (f"M{f(X0 + R)},{f(Y0)} H{f(X1 - R)} A{f(R)},{f(R)} 0 0 1 {f(X1)},{f(Y0 + R)} "
            f"V{f(Y1 - R)} A{f(R)},{f(R)} 0 0 1 {f(X1 - R)},{f(Y1)} H{f(X0 + R)} "
            f"A{f(R)},{f(R)} 0 0 1 {f(X0)},{f(Y1 - R)} V{f(Y0 + R)} A{f(R)},{f(R)} 0 0 1 {f(X0 + R)},{f(Y0)} Z")


def _chev(k=0.75, o=16.5):
    p = [(44, 39), (56, 50), (44, 61)]
    return "M" + " L".join(f"{o + x * k:.2f},{o + y * k:.2f}" for x, y in p)


def android_vectors():
    res = ROOT / "android/app/src/main/res"
    (res / "drawable").mkdir(parents=True, exist_ok=True)
    (res / "mipmap-anydpi-v26").mkdir(parents=True, exist_ok=True)
    sw = 6.5 * 0.75
    fg = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Erzeugt von tools/make_icons.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#AAFFFFFF" android:pathData="{_rr(37, 11, 63, 30, 3)}" />
    <path android:fillColor="#AAFFFFFF" android:pathData="{_rr(37, 70, 63, 89, 3)}" />
    <path android:fillColor="#FFFFFFFF" android:pathData="{_rr(69, 43, 74, 57, 2)}" />
    <path android:fillColor="#FFFFFFFF" android:pathData="{_rr(28, 25, 72, 75, 10)}" />
    <path android:fillColor="#FF1E1B2E" android:pathData="{_rr(33, 30, 67, 70, 6)}" />
    <path android:strokeColor="#FFFF5596" android:strokeWidth="{sw:.2f}"
        android:strokeLineCap="round" android:strokeLineJoin="round"
        android:fillColor="#00000000" android:pathData="{_chev()}" />
</vector>
'''
    # Einfarbig für „Designte Symbole“ (Android 13+): Gehäuse mit ausgespartem Display.
    mono = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Erzeugt von tools/make_icons.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#FF000000" android:pathData="{_rr(37, 11, 63, 30, 3)} {_rr(37, 70, 63, 89, 3)} {_rr(69, 43, 74, 57, 2)}" />
    <path android:fillColor="#FF000000" android:fillType="evenOdd"
        android:pathData="{_rr(28, 25, 72, 75, 10)} {_rr(33, 30, 67, 70, 6)}" />
    <path android:strokeColor="#FF000000" android:strokeWidth="{sw:.2f}"
        android:strokeLineCap="round" android:strokeLineJoin="round"
        android:fillColor="#00000000" android:pathData="{_chev()}" />
</vector>
'''
    bg = '''<?xml version="1.0" encoding="utf-8"?>
<!-- Erzeugt von tools/make_icons.py -->
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <gradient android:angle="270" android:startColor="#FFC81864" android:endColor="#FF6E083C" />
</shape>
'''
    adaptive = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
'''
    (res / "drawable/ic_launcher_foreground.xml").write_text(fg)
    (res / "drawable/ic_launcher_monochrome.xml").write_text(mono)
    (res / "drawable/ic_launcher_background.xml").write_text(bg)
    (res / "mipmap-anydpi-v26/ic_launcher.xml").write_text(adaptive)
    (res / "mipmap-anydpi-v26/ic_launcher_round.xml").write_text(adaptive)


if __name__ == "__main__":
    android_vectors()
