#!/usr/bin/env python3
"""Generates the Arabic (and Android-adapted title) text images of the quest, in pixel style.
Usage: python3 tools/build_ar_images.py <quest dir>"""
import sys, os, shutil
import numpy as np
import arabic_reshaper
from bidi.algorithm import get_display
from PIL import Image, ImageDraw, ImageFont

Q = sys.argv[1]
FONT = ImageFont.truetype(Q + '/fonts/unixel_arabic.ttf', 13, layout_engine=ImageFont.Layout.BASIC)
rs = arabic_reshaper.ArabicReshaper({'delete_harakat': True})

def visual(t): return get_display(rs.reshape(t)) if any('\u0600' <= c <= '\u06ff' for c in t) else t

def text_image(text, fill, outline=None):
    """Tight RGBA image of one line of text, no anti-aliasing."""
    t = visual(text)
    w = int(FONT.getlength(t)) + 6
    mask = Image.new('L', (w, 20), 0)
    d = ImageDraw.Draw(mask); d.fontmode = '1'; d.text((3, 2), t, font=FONT, fill=255)
    out = Image.new('RGBA', (w, 20), (0, 0, 0, 0))
    if outline:
        big = np.array(mask) > 0
        halo = np.zeros_like(big)
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1): halo |= np.roll(np.roll(big, dy, 0), dx, 1)
        a = np.array(out); a[halo] = outline + (255,); out = Image.fromarray(a)
    a = np.array(out); a[np.array(mask) > 0] = fill + (255,)
    img = Image.fromarray(a)
    bbox = img.getbbox()
    return img.crop(bbox) if bbox else img

def paste_center(dst, img, cx, cy):
    dst.alpha_composite(img, (int(cx - img.width / 2), int(cy - img.height / 2)))

def save(img, path):
    os.makedirs(os.path.dirname(path), exist_ok=True); img.save(path)

# ---- HUD action icons: 72x24 cells, one label per row (row 0 is the empty circle)
def label_sheet(src, dst, labels):
    sheet = Image.open(src).convert('RGBA'); circle = sheet.crop((0, 0, 72, 24))
    out = sheet.copy()
    for row, label in labels.items():
        cell = circle.copy()
        paste_center(cell, text_image(label, (255, 255, 255), (0, 0, 0)), 36, 12)
        out.paste(Image.new('RGBA', (72, 24), (0, 0, 0, 0)), (0, row * 24))
        out.alpha_composite(cell, (0, row * 24))
    save(out, dst)

L = Q + '/languages/en/images/'; A = Q + '/languages/ar/images/'
label_sheet(L + 'action_icon.png', A + 'action_icon.png', dict(zip(range(1, 15),
  ['تأكيد', 'التالي', 'معلومات', 'رجوع', 'فحص', 'فتح', 'فعل', 'التقاط', 'رمي', 'إمساك', 'إيقاف', 'تحدث', 'تبديل', 'سباحة'])))
label_sheet(L + 'sword_icon.png', A + 'sword_icon.png', {1: 'حفظ', 2: 'رجوع', 3: 'تأكيد', 4: 'تخطي'})
label_sheet(L + 'pause_icon.png', A + 'pause_icon.png', {1: 'إيقاف', 2: 'رجوع'})

# ---- game over menu
g = Image.open(L + 'gameover_menu.png').convert('RGBA')
a = np.array(g)
a[99:163, 88:236] = (103, 126, 231, 255)          # option text area
a[70:90, 100:220] = (93, 104, 158, 255)           # title bar text area
g = Image.fromarray(a)
paste_center(g, text_image('انتهت اللعبة', (255, 181, 0), (32, 32, 32)), 160, 80)
for i, t in enumerate(['حفظ ومتابعة', 'حفظ وخروج', 'متابعة دون حفظ', 'خروج دون حفظ']):
    paste_center(g, text_image(t, (32, 32, 32)), 160, 107 + 16 * i)
save(g, A + 'gameover_menu.png')

# ---- boss and place names (white text, centered where the English text is)
def retext(src, dst, lines):
    im = Image.open(src).convert('RGBA'); a = np.array(im)
    ys = np.where(a[..., 3].any(axis=1))[0]
    groups, start = [], ys[0]
    for p, n in zip(ys, list(ys[1:]) + [None]):
        if n is None or n - p > 3: groups.append((start, p)); start = n
    out = Image.new('RGBA', im.size, (0, 0, 0, 0))
    for (y0, y1), t in zip(groups, lines):
        cols = np.where(a[y0:y1 + 1, :, 3].any(axis=0))[0]
        paste_center(out, text_image(t, (255, 255, 255)), (cols.min() + cols.max()) / 2, (y0 + y1) / 2)
    save(out, dst)
S = Q + '/sprites/'
boss = {'kholdstare': ['كولدستار', '- العين المتجمدة (لأني احتجت زعيماً) -'], 'moltres': ['مولترس', '- طائر النار الأسطوري -'],
        'mothula': ['موثولا', '- الفراشة المضيئة -'], 'zeldo': ['زيلدو', '- المبدع وسيد هاي-رول -']}
for n, t in boss.items(): retext(S + 'en/texte_boss/%s.png' % n, S + 'ar/texte_boss/%s.png' % n, t)
place = {'beach': 'الشاطئ المنحدر', 'defi_zeldo': 'تحدي زيلدو', 'fire_palace': 'قصر النار', 'forest': 'الغابة الورقية',
         'ice_mountain': 'قمة فريزيزي', 'ice_palace': 'قصر الجليد', 'memories_tower': 'برج الذكريات', 'ruins': 'الأطلال الضبابية',
         'takapa_village': 'قرية تاكابا', 'volcano': 'بركان غرامبل'}
for n, t in place.items(): retext(S + 'en/texte_lieu/%s.png' % n, S + 'ar/texte_lieu/%s.png' % n, [t])

# ---- title screen prompt: a touch screen has no space key
for lang, t in (('en', 'Tap the screen'), ('fr', "Touchez l'écran"), ('ar', 'المس الشاشة')):
    retext(S + 'en/title/title_press_space.png', S + '%s/title/title_press_space.png' % lang, [t])
print('images written')
