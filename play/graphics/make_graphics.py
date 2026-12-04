"""Renders the Play Store icon and feature graphic from the app's own launcher icon.

Shapes and colours copy app/src/main/res/drawable/ic_launcher_background.xml and
ic_launcher_foreground.xml (108x108 viewport). No third-party logos or names.

Run:  python play/graphics/make_graphics.py
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

OUT = Path(__file__).resolve().parent
SS = 4  # supersampling factor for smooth edges
MAGENTA = (0xC2, 0x18, 0x5B)
RED = (0xD3, 0x2F, 0x2F)
RED_ALPHA = 0.55
WHITE = (255, 255, 255, 255)
FONT_DIR = Path("C:/Windows/Fonts")


def blend(a, b, t):
    return tuple(round(a[i] * (1 - t) + b[i] * t) for i in range(3))


def draw_glyph(img, ox, oy, s):
    """Foreground paths; viewport units scaled by s and offset by (ox, oy)."""
    d = ImageDraw.Draw(img)

    def p(x, y):
        return (ox + x * s, oy + y * s)

    # Phone outline: outer rounded rect (33..63, 27..81, r=6) with screen (37..59, 33..75) cut out.
    d.rounded_rectangle([p(33, 27), p(63, 81)], radius=6 * s, fill=WHITE)
    d.rectangle([p(37, 33), p(59, 75)], fill=(0, 0, 0, 0))
    # Play triangle.
    d.polygon([p(44, 46), p(55, 54), p(44, 62)], fill=WHITE)
    # Tally marks.
    for x in (68, 72.5, 77):
        d.rectangle([p(x, 46), p(x + 2.5, 62)], fill=WHITE)


def background(w, h):
    """Magenta with the lower-right half tinted red at 55% (as in the launcher background)."""
    img = Image.new("RGBA", (w, h), MAGENTA + (255,))
    d = ImageDraw.Draw(img)
    d.polygon([(w, 0), (w, h), (0, h)], fill=blend(MAGENTA, RED, RED_ALPHA) + (255,))
    return img


def make_icon():
    size = 512 * SS
    bg = background(size, size)
    glyph = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    # Map the central 84x84 of the 108 viewport onto the 512 canvas (a little padding round the glyph).
    s = size / 84
    draw_glyph(glyph, -12 * s, -12 * s, s)
    out = Image.alpha_composite(bg, glyph).resize((512, 512), Image.LANCZOS)
    out.save(OUT / "icon-512.png")  # 32-bit RGBA PNG, as Play requires


def font(name, px):
    try:
        return ImageFont.truetype(str(FONT_DIR / name), px)
    except OSError:
        return ImageFont.load_default()


def make_feature():
    w, h = 1024 * SS, 500 * SS
    img = background(w, h)
    glyph = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    s = 5.2 * SS
    # Centre the glyph (x 33..79.5, y 27..81 in viewport units) in the left third.
    gx = 60 * SS - 33 * s + (300 * SS - 46.5 * s) / 2
    gy = (h - 54 * s) / 2 - 27 * s
    draw_glyph(glyph, gx, gy, s)
    img = Image.alpha_composite(img, glyph)
    d = ImageDraw.Draw(img)
    x = 400 * SS
    d.text((x, 150 * SS), "Reel Counter", font=font("segoeuib.ttf", 84 * SS), fill=WHITE)
    d.text((x, 270 * SS), "Count every short video you scroll.", font=font("segoeui.ttf", 34 * SS), fill=WHITE)
    d.text((x, 318 * SS), "Set a daily limit. Stays on your phone.", font=font("segoeui.ttf", 34 * SS), fill=WHITE)
    img.resize((1024, 500), Image.LANCZOS).convert("RGB").save(OUT / "feature-1024x500.png")


if __name__ == "__main__":
    make_icon()
    make_feature()
    print("wrote", OUT / "icon-512.png", OUT / "feature-1024x500.png")
