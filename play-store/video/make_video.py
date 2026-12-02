#!/usr/bin/env python3
"""Scanviora 30-second vertical promo (1080x1920, 30 fps).
Usage: make_video.py frames  -> writes key-moment PNGs to ./preview
       make_video.py render  -> renders scenes to ./scenes/*.mp4
"""
import math, os, subprocess, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter

W, H, FPS = 1080, 1920, 30
F = "/usr/share/fonts/opentype/inter/"
def font(w, s): return ImageFont.truetype(F + f"Inter-{w}.otf", s)

LAGOON = (15, 110, 115); LAGOON_DEEP = (10, 76, 80); TEAL_LIGHT = (19, 128, 135)
MIST = (207, 237, 234); SAFFRON = (244, 166, 58); CORAL = (226, 96, 75)
PAPER = (251, 248, 243); INK = (27, 36, 38); GREY = (138, 132, 122); LINE = (216, 210, 198)

# ---------- helpers ----------
def ease(t): t = max(0.0, min(1.0, t)); return t * t * (3 - 2 * t)
def ease_out(t): t = max(0.0, min(1.0, t)); return 1 - (1 - t) ** 3
def ramp(t, a, b): return 0.0 if t <= a else 1.0 if t >= b else (t - a) / (b - a)
def lerp(a, b, t): return a + (b - a) * t
def lerp_c(c1, c2, t): return tuple(int(lerp(a, b, t)) for a, b in zip(c1, c2))

def make_bg():
    bg = Image.new("RGB", (W, H))
    px = bg.load()
    for y in range(H):
        for x in range(0, W, 1):
            t = (x / W * 0.35 + y / H * 0.65)
            px[x, y] = lerp_c(TEAL_LIGHT, LAGOON_DEEP, t)
    d = ImageDraw.Draw(bg, "RGBA")
    d.ellipse((620, -260, 1340, 460), fill=(255, 255, 255, 13))
    d.ellipse((-300, 1500, 420, 2220), fill=(244, 166, 58, 22))
    return bg
BG = make_bg()

def overlay(base, layer, xy=(0, 0), opacity=1.0):
    """Alpha-composite RGBA layer onto RGB base at xy with extra opacity."""
    if opacity <= 0: return
    if opacity < 1:
        a = layer.getchannel("A").point(lambda v: int(v * opacity))
        layer = layer.copy(); layer.putalpha(a)
    base.paste(layer, (int(xy[0]), int(xy[1])), layer)

def text_layer(txt, fnt, fill, width=W, align="center", spacing=10):
    tmp = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
    box = tmp.multiline_textbbox((0, 0), txt, font=fnt, align=align, spacing=spacing)
    th = box[3] + 20
    lay = Image.new("RGBA", (width, th), (0, 0, 0, 0))
    ImageDraw.Draw(lay).multiline_text((width / 2, 0), txt, font=fnt, fill=fill, anchor="ma", align=align, spacing=spacing)
    return lay

def caption(frame, t, title, sub=None, y=230):
    """Title slides up and fades in during the first 0.5 s of a scene."""
    k = ease_out(ramp(t, 0.05, 0.6))
    overlay(frame, text_layer(title, font("ExtraBold", 78), PAPER, spacing=6), (0, y + (1 - k) * 40), k)
    if sub:
        k2 = ease_out(ramp(t, 0.25, 0.85))
        overlay(frame, text_layer(sub, font("Medium", 40), MIST, spacing=10), (0, y + 190 + (1 - k2) * 30), k2)

# ---------- document artwork ----------
def make_doc(w=520, h=700, dirty=False):
    doc = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(doc)
    fold = int(w * 0.13)
    d.polygon([(0, 0), (w - fold, 0), (w, fold), (w, h), (0, h)], fill=PAPER)
    d.polygon([(w - fold, 0), (w - fold, fold), (w, fold)], fill=LINE)
    m = int(w * 0.09)
    d.text((m, int(h * 0.07)), "INVOICE", font=font("ExtraBold", int(w * 0.085)), fill=LAGOON)
    d.text((m, int(h * 0.165)), "Lakeside Supplies Ltd", font=font("SemiBold", int(w * 0.045)), fill=INK)
    d.text((m, int(h * 0.215)), "No. 1042 · Nairobi", font=font("Regular", int(w * 0.036)), fill=GREY)
    y = int(h * 0.31)
    for i, (item, amt) in enumerate([("Printer paper A4", "3,200"), ("Toner cartridge", "6,800"), ("Delivery", "500"), ("Binders x10", "2,000")]):
        d.text((m, y), item, font=font("Regular", int(w * 0.04)), fill=INK)
        d.text((w - m, y), amt, font=font("Medium", int(w * 0.04)), fill=INK, anchor="ra")
        y += int(h * 0.075)
        d.line((m, y - int(h * 0.02), w - m, y - int(h * 0.02)), fill=LINE, width=2)
    d.rectangle((m, int(h * 0.68), w - m, int(h * 0.68) + 4), fill=INK)
    d.text((m, int(h * 0.71)), "TOTAL", font=font("Bold", int(w * 0.05)), fill=INK)
    d.text((w - m, int(h * 0.71)), "KES 12,500", font=font("ExtraBold", int(w * 0.05)), fill=LAGOON, anchor="ra")
    for i in range(3):
        yy = int(h * (0.84 + i * 0.045))
        d.rectangle((m, yy, m + int((w - 2 * m) * (0.9 - i * 0.25)), yy + int(h * 0.012)), fill=LINE)
    if dirty:  # shadowed, low-contrast phone photo look
        shade = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        sd = ImageDraw.Draw(shade)
        for i in range(h):
            a = int(110 * (i / h) ** 1.4)
            sd.line((0, i, w, i), fill=(70, 60, 45, a))
        sd.ellipse((-w * 0.6, -h * 0.3, w * 0.7, h * 0.5), fill=(40, 30, 20, 40))
        shade = shade.filter(ImageFilter.GaussianBlur(30))
        mask = doc.getchannel("A")
        doc = Image.alpha_composite(doc, Image.composite(shade, Image.new("RGBA", (w, h)), mask))
        doc = Image.blend(doc, Image.new("RGBA", (w, h), (205, 195, 175, 255)), 0.18)
        doc.putalpha(mask)
    return doc
DOC = make_doc()
DOC_DIRTY = make_doc(dirty=True)

def perspective_coeffs(dst, src):
    """Coefficients for Image.transform(PERSPECTIVE) mapping output points dst -> input points src."""
    import numpy as np
    A, B = [], []
    for (x, y), (u, v) in zip(dst, src):
        A.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); B.append(u)
        A.append([0, 0, 0, x, y, 1, -v * x, -v * y]); B.append(v)
    return list(np.linalg.solve(np.array(A, float), np.array(B, float)))

def warp_doc(doc, quad, size):
    w, h = doc.size
    c = perspective_coeffs(quad, [(0, 0), (w, 0), (w, h), (0, h)])
    return doc.transform(size, Image.PERSPECTIVE, c, Image.BICUBIC)

# ---------- phone ----------
PW, PH = 640, 1300
SX, SY, SW, SH = 22, 22, PW - 44, PH - 44   # screen rect inside phone
def phone_frame():
    ph = Image.new("RGBA", (PW, PH), (0, 0, 0, 0))
    d = ImageDraw.Draw(ph)
    d.rounded_rectangle((0, 0, PW - 1, PH - 1), 84, fill=(18, 24, 26))
    d.rounded_rectangle((3, 3, PW - 4, PH - 4), 82, outline=(60, 70, 72), width=3)
    return ph
PHONE = phone_frame()
def screen_mask():
    m = Image.new("L", (SW, SH), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, SW - 1, SH - 1), 64, fill=255)
    return m
SMASK = screen_mask()
PX, PY = (W - PW) // 2, 520   # phone position on canvas

def place_phone(frame, screen, t_in, rise=True):
    k = ease_out(ramp(t_in, 0, 0.6)) if rise else 1
    ph = PHONE.copy()
    ph.paste(screen.convert("RGB"), (SX, SY), SMASK)
    d = ImageDraw.Draw(ph)
    d.ellipse((PW / 2 - 12, SY + 18, PW / 2 + 12, SY + 42), fill=(10, 12, 13))  # camera hole
    shadow = Image.new("RGBA", (PW + 120, PH + 120), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((60, 80, PW + 60, PH + 60), 84, fill=(0, 0, 0, 90))
    shadow = shadow.filter(ImageFilter.GaussianBlur(30))
    y = PY + (1 - k) * 160
    overlay(frame, shadow, (PX - 60, y - 40), k)
    overlay(frame, ph, (PX, y), k)

def app_bar(scr, title="Scanviora"):
    d = ImageDraw.Draw(scr)
    d.rectangle((0, 0, SW, 150), fill=PAPER)
    # mini scan icon
    d.rounded_rectangle((36, 82, 66, 116), 6, outline=LAGOON, width=4)
    d.line((30, 99, 72, 99), fill=SAFFRON, width=5)
    d.text((84, 99), title, font=font("Bold", 38), fill=INK, anchor="lm")

def chip(d, x, y, label, on, size=26):
    f = font("SemiBold", size)
    w = d.textlength(label, font=f) + 34
    d.rounded_rectangle((x, y, x + w, y + 56), 28, fill=LAGOON if on else (237, 231, 221))
    d.text((x + w / 2, y + 28), label, font=f, fill=PAPER if on else INK, anchor="mm")
    return x + w + 12

# ---------- scenes (each returns a frame for local time t) ----------
def scene_hook(t, dur):
    fr = BG.copy()
    caption(fr, t, "Paperwork\npiling up?", "Receipts. Invoices. Notes.\nCertificates. Contracts.", y=300)
    # floating papers
    for i, (x0, y0, rot, s, delay) in enumerate([(90, 820, -14, 0.66, 0.3), (540, 760, 10, 0.72, 0.5), (300, 1130, 4, 0.8, 0.7), (620, 1260, -8, 0.62, 0.9)]):
        k = ease_out(ramp(t, delay, delay + 0.7))
        doc = DOC_DIRTY.resize((int(520 * s), int(700 * s)))
        doc = doc.rotate(rot + math.sin(t * 1.5 + i) * 3, expand=True, resample=Image.BICUBIC)
        overlay(fr, doc, (x0 + math.sin(t + i) * 12, y0 + (1 - k) * 300 + math.cos(t * 1.3 + i) * 10), k)
    return fr

def scene_logo(t, dur):
    fr = BG.copy()
    k = ease_out(ramp(t, 0.0, 0.7))
    s = lerp(0.6, 1.0, k)
    icon = Image.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "graphics", "icon-512.png")).convert("RGBA")
    m = Image.new("L", (512, 512), 0); ImageDraw.Draw(m).rounded_rectangle((0, 0, 511, 511), 112, fill=255); icon.putalpha(m)
    size = int(420 * s); ic = icon.resize((size, size), Image.LANCZOS)
    overlay(fr, ic, ((W - size) / 2, 620 - size / 2 + 100), k)
    # beam sweep over icon
    by = lerp(-60, 60, ease(ramp(t, 0.8, 2.2)))
    if 0.8 < t < 2.4:
        beam = Image.new("RGBA", (520, 24), SAFFRON + (200,))
        overlay(fr, beam.filter(ImageFilter.GaussianBlur(3)), ((W - 520) / 2, 720 + by * 3), 0.6)
    k2 = ease_out(ramp(t, 0.6, 1.2))
    overlay(fr, text_layer("Scanviora", font("ExtraBold", 132), PAPER), (0, 1000 + (1 - k2) * 40), k2)
    k3 = ease_out(ramp(t, 1.0, 1.6))
    overlay(fr, text_layer("PDF Scanner", font("SemiBold", 54), SAFFRON), (0, 1170 + (1 - k3) * 30), k3)
    k4 = ease_out(ramp(t, 1.4, 2.0))
    overlay(fr, text_layer("Your phone is now a document scanner", font("Medium", 40), MIST), (0, 1280), k4)
    return fr

def camera_screen(t):
    scr = Image.new("RGBA", (SW, SH), (0, 0, 0, 255))
    d = ImageDraw.Draw(scr)
    for y in range(SH):  # wooden table
        c = lerp_c((96, 64, 42), (64, 42, 28), y / SH)
        d.line((0, y, SW, y), fill=c)
    for i in range(14):
        yy = 60 + i * 95
        d.line((0, yy, SW, yy + 30), fill=(80, 54, 36), width=3)
    skew = [(120, 300), (500, 250), (540, 900), (70, 960)]
    flat = [(40, 190), (SW - 40, 190), (SW - 40, 190 + (SW - 80) * 700 / 520), (40, 190 + (SW - 80) * 700 / 520)]
    k = ease(ramp(t, 2.6, 3.4))
    quad = [(lerp(a[0], b[0], k), lerp(a[1], b[1], k)) for a, b in zip(skew, flat)]
    src = DOC_DIRTY if t < 2.9 else DOC
    scr.alpha_composite(warp_doc(src, quad, (SW, SH)))
    if k > 0:  # page becomes the app's paper background
        bgk = Image.new("RGBA", (SW, SH), PAPER + (int(255 * k),))
        under = scr.copy(); scr = Image.alpha_composite(Image.new("RGBA", (SW, SH), (0, 0, 0, 255)), bgk)
        scr.alpha_composite(warp_doc(src, quad, (SW, SH)))
        if k < 1: scr = Image.blend(under, scr, k)
    d = ImageDraw.Draw(scr)
    # detected edges
    ka = ease_out(ramp(t, 0.9, 1.3)) * (1 - ramp(t, 2.5, 2.8))
    if ka > 0:
        a = int(255 * ka)
        d.polygon(quad, outline=SAFFRON + (a,), width=6)
        for p in quad:
            d.ellipse((p[0] - 20, p[1] - 20, p[0] + 20, p[1] + 20), fill=(255, 255, 255, a))
            d.ellipse((p[0] - 13, p[1] - 13, p[0] + 13, p[1] + 13), fill=LAGOON + (a,))
    # scan beam
    if 1.5 < t < 2.5:
        yb = lerp(240, 980, ease(ramp(t, 1.5, 2.4)))
        d.rectangle((0, yb - 5, SW, yb + 5), fill=SAFFRON + (230,))
        glow = Image.new("RGBA", (SW, SH), (0, 0, 0, 0))
        ImageDraw.Draw(glow).rectangle((0, yb - 40, SW, yb), fill=SAFFRON + (60,))
        scr = Image.alpha_composite(scr, glow.filter(ImageFilter.GaussianBlur(14)))
        d = ImageDraw.Draw(scr)
    # shutter + badge
    if t < 2.6:
        d.ellipse((SW / 2 - 62, SH - 190, SW / 2 + 62, SH - 66), fill=(255, 255, 255, 235))
        d.ellipse((SW / 2 - 50, SH - 178, SW / 2 + 50, SH - 78), fill=SAFFRON)
        if ka > 0.5:
            f = font("SemiBold", 28)
            d.rounded_rectangle((SW / 2 - 170, 120, SW / 2 + 170, 180), 30, fill=(0, 0, 0, 150))
            d.text((SW / 2, 150), "Edges detected", font=f, fill=PAPER, anchor="mm")
    return scr

def scene_scan(t, dur):
    fr = BG.copy()
    caption(fr, t, "Snap it.", "Edges found automatically,\nperspective fixed for you", y=120)
    place_phone(fr, camera_screen(t), t)
    return fr

def scene_clean(t, dur):
    fr = BG.copy()
    caption(fr, t, "Crisp & clean.", "Shadows gone, text sharp", y=120)
    scr = Image.new("RGBA", (SW, SH), PAPER + (255,))
    app_bar(scr, "Crop & enhance")
    rect = (40, 190, SW - 40, 190 + (SW - 80) * 700 / 520)
    dw, dh = int(rect[2] - rect[0]), int(rect[3] - rect[1])
    dirty = DOC_DIRTY.resize((dw, dh)); clean = DOC.resize((dw, dh))
    scr.alpha_composite(dirty, (int(rect[0]), int(rect[1])))
    wipe = ease(ramp(t, 0.8, 2.3))
    if wipe > 0:
        cw = max(1, int(dw * wipe))
        scr.alpha_composite(clean.crop((0, 0, cw, dh)), (int(rect[0]), int(rect[1])))
        d = ImageDraw.Draw(scr)
        x = rect[0] + cw
        if wipe < 1: d.rectangle((x - 3, rect[1] - 10, x + 3, rect[3] + 10), fill=SAFFRON)
    d = ImageDraw.Draw(scr)
    on = 1 if t > 0.8 else 0
    x = 26
    for i, lab in enumerate(["Original", "Enhanced", "Gray", "B&W"]):
        x = chip(d, x, rect[3] + 40, lab, i == on, size=23)
    # sliders
    for i, lab in enumerate(["Brightness", "Contrast"]):
        yy = rect[3] + 150 + i * 90
        d.text((40, yy), lab, font=font("SemiBold", 24), fill=INK)
        d.rounded_rectangle((40, yy + 44, SW - 40, yy + 52), 4, fill=(225, 219, 208))
        kx = lerp(0.5, 0.62 + i * 0.06, ease(ramp(t, 1.0, 2.0)))
        d.rounded_rectangle((40, yy + 44, 40 + (SW - 80) * kx, yy + 52), 4, fill=LAGOON)
        cx = 40 + (SW - 80) * kx
        d.ellipse((cx - 16, yy + 32, cx + 16, yy + 64), fill=LAGOON)
    place_phone(fr, scr, t)
    return fr

def scene_search(t, dur):
    fr = BG.copy()
    caption(fr, t, "Find any word.", "On-device text recognition.\nWorks offline.", y=120)
    scr = Image.new("RGBA", (SW, SH), PAPER + (255,))
    app_bar(scr)
    d = ImageDraw.Draw(scr)
    d.rounded_rectangle((28, 170, SW - 28, 250), 40, outline=GREY, width=3)
    d.ellipse((56, 194, 84, 222), outline=INK, width=4); d.line((80, 218, 92, 230), fill=INK, width=4)
    q = "lakeside"
    n = int(len(q) * ramp(t, 0.6, 1.6))
    typed = q[:n]
    d.text((110, 210), typed if typed else "Search titles, tags and text", font=font("Medium", 30), fill=INK if typed else GREY, anchor="lm")
    if typed and int(t * 2) % 2 == 0 and n < len(q):
        tw = d.textlength(typed, font=font("Medium", 30)); d.line((112 + tw, 192, 112 + tw, 228), fill=LAGOON, width=3)
    # results
    k = ease_out(ramp(t, 1.8, 2.4))
    if k > 0:
        card = Image.new("RGBA", (SW - 56, 270), (0, 0, 0, 0))
        cd = ImageDraw.Draw(card)
        cd.rounded_rectangle((0, 0, SW - 57, 269), 26, fill=(244, 239, 231))
        th = DOC.resize((120, 162)); card.alpha_composite(th, (22, 54))
        cd.text((166, 46), "Invoice – Lakeside", font=font("Bold", 30), fill=INK)
        cd.text((166, 92), "Page 1", font=font("SemiBold", 24), fill=LAGOON)
        f = font("Regular", 25)
        x0, y0 = 166, 140
        parts = [("…invoice from ", False), ("Lakeside", True)]
        x = x0
        for txt, hi in parts:
            wdt = cd.textlength(txt, font=f)
            if hi: cd.rounded_rectangle((x - 4, y0 - 4, x + wdt + 4, y0 + 34), 6, fill=(244, 166, 58, 120))
            cd.text((x, y0), txt, font=font("Bold", 25) if hi else f, fill=INK); x += wdt
        cd.text((x0, y0 + 46), "Supplies Ltd, Nairobi…", font=f, fill=INK)
        scr.alpha_composite(card if k >= 1 else card, (28, int(290 + (1 - k) * 80)))
        if k < 1:
            pass
    k2 = ease_out(ramp(t, 2.3, 2.9))
    if k2 > 0:
        card2 = Image.new("RGBA", (SW - 56, 200), (0, 0, 0, 0))
        cd = ImageDraw.Draw(card2)
        cd.rounded_rectangle((0, 0, SW - 57, 199), 26, fill=(244, 239, 231))
        cd.rounded_rectangle((22, 30, 122, 170), 8, fill=(237, 231, 221))
        cd.text((150, 50), "Receipts – March", font=font("Bold", 30), fill=INK)
        cd.text((150, 96), "Title or tag match", font=font("Regular", 25), fill=GREY)
        tmp = scr.copy(); tmp.alpha_composite(card2, (28, int(590 + (1 - k2) * 80)))
        scr = Image.blend(scr, tmp, k2)
    place_phone(fr, scr, t)
    return fr

def scene_export(t, dur):
    fr = BG.copy()
    caption(fr, t, "Share your way.", "PDF, searchable PDF, Word,\nJPG or text. Share or print.", y=120)
    scr = Image.new("RGBA", (SW, SH), PAPER + (255,))
    app_bar(scr, "Export & share")
    d = ImageDraw.Draw(scr)
    d.text((40, 190), "FORMAT", font=font("Bold", 24), fill=LAGOON)
    fmts = [("PDF", "Images only"), ("Searchable PDF", "Select & search the text"), ("Word (.docx)", "Editable text"), ("JPG images", "One image per page"), ("Plain text (.txt)", "Recognized text")]
    sel = 1
    for i, (a, b) in enumerate(fmts):
        k = ease_out(ramp(t, 0.3 + i * 0.15, 0.7 + i * 0.15))
        if k <= 0: continue
        y = 240 + i * 112 + (1 - k) * 30
        row = Image.new("RGBA", (SW, 112), (0, 0, 0, 0)); rd = ImageDraw.Draw(row)
        rd.ellipse((40, 30, 80, 70), outline=LAGOON if i == sel else GREY, width=4)
        if i == sel: rd.ellipse((50, 40, 70, 60), fill=LAGOON)
        rd.text((104, 22), a, font=font("SemiBold", 31), fill=INK)
        rd.text((104, 62), b, font=font("Regular", 23), fill=GREY)
        overlay(scr, row, (0, y), k)
    d = ImageDraw.Draw(scr)
    kp = ease_out(ramp(t, 1.4, 1.9))
    if kp > 0:
        row = Image.new("RGBA", (SW, 90), (0, 0, 0, 0)); rd = ImageDraw.Draw(row)
        rd.text((40, 26), "Password-protect PDF", font=font("SemiBold", 28), fill=INK)
        rd.rounded_rectangle((SW - 140, 22, SW - 40, 70), 24, fill=LAGOON)
        rd.ellipse((SW - 88, 26, SW - 46, 66), fill=PAPER)
        overlay(scr, row, (0, 830), kp)
    kb = ease_out(ramp(t, 1.8, 2.3))
    if kb > 0:
        pulse = 1 + 0.04 * math.sin(max(0, t - 2.3) * 7) * (t > 2.3)
        bw, bh = 220 * pulse, 84 * pulse
        row = Image.new("RGBA", (SW, 140), (0, 0, 0, 0)); rd = ImageDraw.Draw(row)
        cx = 40 + bw / 2
        rd.rounded_rectangle((cx - bw / 2, 70 - bh / 2, cx + bw / 2, 70 + bh / 2), 42, fill=LAGOON)
        rd.text((cx, 70), "Share", font=font("Bold", 32), fill=PAPER, anchor="mm")
        for j, lab in enumerate(["Save", "Print"]):
            x = 290 + j * 150
            rd.rounded_rectangle((x, 28, x + 130, 112), 42, outline=LAGOON, width=3)
            rd.text((x + 65, 70), lab, font=font("Bold", 30), fill=LAGOON, anchor="mm")
        overlay(scr, row, (0, 940), kb)
    place_phone(fr, scr, t)
    return fr

def scene_end(t, dur):
    fr = BG.copy()
    icon = Image.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "graphics", "icon-512.png")).convert("RGBA")
    m = Image.new("L", (512, 512), 0); ImageDraw.Draw(m).rounded_rectangle((0, 0, 511, 511), 112, fill=255); icon.putalpha(m)
    k = ease_out(ramp(t, 0.0, 0.6))
    ic = icon.resize((300, 300), Image.LANCZOS)
    overlay(fr, ic, ((W - 300) / 2, 330 + (1 - k) * 40), k)
    k2 = ease_out(ramp(t, 0.3, 0.9))
    overlay(fr, text_layer("Scanviora", font("ExtraBold", 120), PAPER), (0, 700 + (1 - k2) * 30), k2)
    overlay(fr, text_layer("PDF Scanner", font("SemiBold", 50), SAFFRON), (0, 860), k2)
    k3 = ease_out(ramp(t, 0.8, 1.4))
    overlay(fr, text_layer("Scan.  Search.  Share.", font("Bold", 64), PAPER), (0, 1040 + (1 - k3) * 30), k3)
    k4 = ease_out(ramp(t, 1.2, 1.8))
    lock = Image.new("RGBA", (W, 120), (0, 0, 0, 0)); ld = ImageDraw.Draw(lock)
    msg = "Your documents never leave your phone"
    f = font("Medium", 38); tw = ld.textlength(msg, font=f); x0 = (W - tw - 56) / 2
    ld.rounded_rectangle((x0, 52, x0 + 34, 86), 6, fill=MIST)
    ld.arc((x0 + 5, 30, x0 + 29, 66), 180, 360, fill=MIST, width=5)
    ld.text((x0 + 56, 69), msg, font=f, fill=MIST, anchor="lm")
    overlay(fr, lock, (0, 1160), k4)
    k5 = ease_out(ramp(t, 1.7, 2.3))
    pill = Image.new("RGBA", (W, 170), (0, 0, 0, 0)); pd = ImageDraw.Draw(pill)
    pd.rounded_rectangle((150, 20, W - 150, 150), 65, fill=SAFFRON)
    pd.text((W / 2, 64), "Free on Google Play", font=font("ExtraBold", 50), fill=LAGOON_DEEP, anchor="mm")
    pd.text((W / 2, 114), "Search “Scanviora”", font=font("SemiBold", 32), fill=LAGOON_DEEP, anchor="mm")
    overlay(fr, pill, (0, 1400 + (1 - k5) * 40), k5)
    return fr

SCENES = [("01_hook", scene_hook, 3.5), ("02_logo", scene_logo, 3.5), ("03_scan", scene_scan, 5.0),
          ("04_clean", scene_clean, 4.0), ("05_search", scene_search, 4.5), ("06_export", scene_export, 4.5),
          ("07_end", scene_end, 5.0)]
FADE = 0.25  # dip-from/to-background inside each scene file

def frame_at(fn, t, dur):
    fr = fn(t, dur)
    a = min(1.0, t / FADE, (dur - t) / FADE)
    if a < 1: fr = Image.blend(BG, fr, max(0.0, a))
    return fr

def render():
    os.makedirs("scenes", exist_ok=True)
    for name, fn, dur in SCENES:
        out = f"scenes/{name}.mp4"; tmp = f"scenes/{name}.tmp.mp4"
        n = int(round(dur * FPS))
        p = subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
                              "-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p", "-r", str(FPS), tmp], stdin=subprocess.PIPE)
        for i in range(n):
            p.stdin.write(frame_at(fn, i / FPS, dur).tobytes())
        p.stdin.close()
        if p.wait() != 0: sys.exit(f"ffmpeg failed on {name}")
        os.replace(tmp, out); print("rendered", out, flush=True)

def previews():
    os.makedirs("preview", exist_ok=True)
    picks = {"01_hook": 2.5, "02_logo": 2.6, "03_scan": [1.8, 4.2], "04_clean": 1.6, "05_search": 3.2, "06_export": 3.0, "07_end": 3.5}
    for name, fn, dur in SCENES:
        ts = picks[name]; ts = ts if isinstance(ts, list) else [ts]
        for t in ts:
            frame_at(fn, t, dur).save(f"preview/{name}_{t}.jpg", quality=85)


# ---------- store screenshots ----------
def mini_doc(kind, w, h):
    im = Image.new("RGBA", (w, h), PAPER + (255,)); d = ImageDraw.Draw(im)
    if kind == "invoice":
        return DOC.resize((w, int(w * 700 / 520))).crop((0, 0, w, h))
    if kind == "receipt":
        d.rectangle((0, 0, w, h), fill=(237, 231, 221))
        rw = int(w * 0.55); x0 = (w - rw) // 2
        d.rectangle((x0, 8, x0 + rw, h), fill=PAPER)
        d.text((w / 2, 28), "RECEIPT", font=font("Bold", 16), fill=INK, anchor="mm")
        for i in range(8):
            y = 52 + i * 22
            d.rectangle((x0 + 12, y, x0 + rw * (0.55 if i % 2 else 0.7), y + 6), fill=LINE)
            d.rectangle((x0 + rw - 40, y, x0 + rw - 12, y + 6), fill=GREY)
        return im
    if kind == "certificate":
        d.rectangle((6, 6, w - 7, h - 7), outline=SAFFRON, width=4)
        d.rectangle((14, 14, w - 15, h - 15), outline=LAGOON, width=2)
        d.text((w / 2, 50), "CERTIFICATE", font=font("ExtraBold", 18), fill=LAGOON, anchor="mm")
        d.text((w / 2, 76), "of title", font=font("Medium", 14), fill=GREY, anchor="mm")
        for i in range(3):
            d.rectangle((w * 0.2, 105 + i * 22, w * 0.8, 111 + i * 22), fill=LINE)
        d.ellipse((w / 2 - 22, h - 70, w / 2 + 22, h - 26), outline=CORAL, width=4)
        return im
    # notes
    for i in range(9):
        y = 40 + i * 24
        d.line((10, y, w - 10, y), fill=(200, 222, 230), width=2)
    d.line((34, 0, 34, h), fill=(240, 170, 160), width=2)
    for i, ww in enumerate([0.7, 0.55, 0.8, 0.4, 0.65]):
        d.line((44, 34 + i * 24, 44 + (w - 60) * ww, 30 + i * 24), fill=(40, 70, 140), width=3)
    return im

def scene_library(t, dur):
    fr = BG.copy()
    caption(fr, t, "All your scans,\norganized.", "Folders, tags, favorites", y=110)
    scr = Image.new("RGBA", (SW, SH), PAPER + (255,))
    app_bar(scr)
    d = ImageDraw.Draw(scr)
    d.rounded_rectangle((28, 170, SW - 28, 250), 40, outline=GREY, width=3)
    d.ellipse((56, 194, 84, 222), outline=INK, width=4); d.line((80, 218, 92, 230), fill=INK, width=4)
    d.text((110, 210), "Search titles, tags and text", font=font("Medium", 28), fill=GREY, anchor="lm")
    x = 28
    for i, lab in enumerate(["All", "Favorites", "Receipts", "#tax"]):
        x = chip(d, x, 275, lab, i == 0, size=24)
    d.text((32, 365), "RECENT SCANS", font=font("Bold", 22), fill=LAGOON)
    cards = [("Invoice – Lakeside", "3 pg · 02/12/26", False, "invoice"), ("Receipts – March", "5 pg · 28/11/26", True, "receipt"),
             ("Land certificate", "2 pg · 20/11/26", True, "certificate"), ("Meeting notes", "1 pg · 18/11/26", False, "notes")]
    cw, chh = (SW - 28 * 2 - 20) // 2, 360
    for i, (title, meta, fav, kind) in enumerate(cards):
        cx = 28 + (i % 2) * (cw + 20); cy = 405 + (i // 2) * (chh + 20)
        d.rounded_rectangle((cx, cy, cx + cw, cy + chh), 22, fill=(244, 239, 231))
        d.rounded_rectangle((cx, cy, cx + cw, cy + 250), 22, fill=(237, 231, 221))
        scr.alpha_composite(mini_doc(kind, cw - 70, 230), (cx + 35, cy + 20))
        d = ImageDraw.Draw(scr)
        hx, hy = cx + cw - 44, cy + 32
        if fav: d.text((hx, hy), "♥", font=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 34), fill=CORAL, anchor="mm")
        d.text((cx + 18, cy + 270), title, font=font("SemiBold", 25), fill=INK)
        d.text((cx + 18, cy + 308), meta, font=font("Regular", 21), fill=GREY)
    # Scan FAB
    fx, fy = SW - 260, SH - 112
    d.rounded_rectangle((fx, fy, fx + 210, fy + 88), 28, fill=SAFFRON)
    d.rounded_rectangle((fx + 34, fy + 28, fx + 62, fy + 60), 5, outline=INK, width=4)
    d.line((fx + 28, fy + 44, fx + 68, fy + 44), fill=INK, width=4)
    d.text((fx + 84, fy + 44), "Scan", font=font("Bold", 32), fill=INK, anchor="lm")
    place_phone(fr, scr, 1.0, rise=False)
    return fr

def screenshots():
    os.makedirs("screenshots", exist_ok=True)
    shots = [("1-library", scene_library, 5.0, 3.0), ("2-scan", scene_scan, 5.0, 1.35), ("3-clean", scene_clean, 4.0, 3.2),
             ("4-search", scene_search, 4.5, 3.6), ("5-export", scene_export, 4.5, 3.6)]
    for name, fn, dur, t in shots:
        fn(t, dur).convert("RGB").save(f"screenshots/scanviora-{name}.png", optimize=True)

if __name__ == "__main__":
    os.chdir(os.path.dirname(os.path.abspath(__file__)))
    {"render": render, "screenshots": screenshots}.get((sys.argv[1:] or ["frames"])[0], previews)()
