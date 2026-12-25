#!/usr/bin/env python3
"""Builds languages/ar from the English files and the Arabic translations in tools/.
Solarus draws text left-to-right without shaping, so Arabic is shaped (joined letters) and
reordered into visual order here, then wrapped and right-padded to the dialog box width.
Usage: pip install arabic-reshaper python-bidi pillow; python3 tools/build_arabic.py <quest dir>"""
import re, sys, os, glob
import arabic_reshaper
from bidi.algorithm import get_display
from PIL import ImageFont

Q = sys.argv[1]; HERE = os.path.dirname(os.path.abspath(__file__))
PX, WIDTH = 13, 186   # font size and usable dialog line width in pixels (160 for dialogs with an icon)
font = ImageFont.truetype(Q + '/fonts/unixel_arabic.ttf', PX, layout_engine=ImageFont.Layout.BASIC)
rs = arabic_reshaper.ArabicReshaper({'delete_harakat': True, 'support_ligatures': True})
SPACE = font.getlength(' ')

def visual(text):
    """Logical Arabic -> shaped, visual-order string. '$v' (variable) stays a unit."""
    parts = text.split('$v')
    return '$v'.join(get_display(rs.reshape(p)) for p in reversed(parts))
def width(text): return font.getlength(rs.reshape(text.replace('$v', '00')))

def wrap(text, limit=WIDTH):
    lines, cur = [], ''
    for word in text.split(' '):
        trial = (cur + ' ' + word).strip()
        if cur and width(trial) > limit: lines.append(cur); cur = word
        else: cur = trial
    return lines + [cur] if cur else lines
def line_out(logical, pad=False):
    return visual(logical)  # right alignment is done by the dialog box at draw time

def load_tsv(path):
    d = {}
    if os.path.exists(path):
        for l in open(path, encoding='utf-8'):
            if '\t' in l: k, v = l.rstrip('\n').split('\t', 1); d[k] = v
    return d

# ---- strings
en = open(Q + '/languages/en/text/strings.dat', newline='', encoding='utf-8').read().replace('\r', '')
tr = load_tsv(HERE + '/ar_strings.txt'); out = []
for k, v in re.findall(r'text\{ key = "([^"]+)", value = "(.*?)" \}', en):
    out.append('text{ key = "%s", value = "%s" }' % (k, '$'.join(visual(s) for s in tr[k].split('$')) if k in tr else v))
os.makedirs(Q + '/languages/ar/text', exist_ok=True)
open(Q + '/languages/ar/text/strings.dat', 'w', newline='', encoding='utf-8').write('\r\n'.join(out) + '\r\n')
missing_s = [k for k, _ in re.findall(r'text\{ key = "([^"]+)", value = "(.*?)" \}', en) if k not in tr]

# ---- dialogs: id <TAB> paragraph | paragraph ...   (question dialogs: the last two items are the answers)
dtr = {}
for f in sorted(glob.glob(HERE + '/ar_dialogs*.txt')): dtr.update(load_tsv(f))
src = open(Q + '/languages/en/text/dialogs.dat', newline='', encoding='utf-8').read().replace('\r', '')
blocks = re.split(r'(?m)^dialog\{', src)[1:]; res = []; done = 0
for b in blocks:
    did = re.search(r'id = "([^"]+)"', b).group(1)
    head, body = re.search(r'^(.*?text = \[\[)\n?(.*?)\]\](.*)$', b, re.S).group(1, 2)
    tail = re.search(r'\]\](.*)$', b, re.S).group(1)
    if did in dtr:
        items = dtr[did].split('|'); q = 'question = "1"' in head
        answers = items[-2:] if q else []; pars = items[:-2] if q else items
        text = ''
        for i, p in enumerate(pars):
            tok = re.match(r'(\$[0-9])', p); tok = tok.group(1) if tok else ''
            lines = wrap(p[len(tok):].strip(), 160 if re.search(r'\bicon\s*=', head) else WIDTH)
            vis = [line_out(l) for l in lines]
            if tok and vis: vis[0] = tok + vis[0]
            if i < len(pars) - 1 or (not q and '$0' in body.rstrip()[-3:]):
                text += '\n'.join(vis) + '$0\n' + '\n' * max(0, 3 - len(vis))
            else: text += '\n'.join(vis) + '\n'
        for a in answers: text += line_out(a) + '\n'
        body = text; done += 1
    res.append('dialog{' + head + '\n' + body + ']]' + tail.rstrip('\n') + '\n')
open(Q + '/languages/ar/text/dialogs.dat', 'w', newline='', encoding='utf-8').write(''.join(r + '\n' for r in res).replace('\n', '\r\n'))
print('strings missing:', missing_s); print('dialogs translated: %d / %d' % (done, len(blocks)))
