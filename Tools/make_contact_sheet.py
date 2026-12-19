#!/usr/bin/env python3
"""Compose a single contact-sheet preview of the NOOP brand pack."""
import os
from PIL import Image, ImageDraw, ImageFont
from make_icon import hx, PAPER

SRC = os.path.expanduser('~/Downloads/noop-brand')
HNE = '/System/Library/Fonts/HelveticaNeue.ttc'
TEXT = hx('#1D1B18'); SUB = hx('#57524B'); MUT = hx('#7A756D')
HAIR = hx('#E6E1D9')

def font(px, bold=True):
    idx = 1 if bold else 10  # HelveticaNeue: 1=Bold, 10=Medium (upright)
    try: return ImageFont.truetype(HNE, px, index=idx)
    except Exception:
        return ImageFont.truetype('/System/Library/Fonts/Supplemental/Arial.ttf', px)

W, H = 1600, 2180
sheet = Image.new('RGBA', (W, H), PAPER + (255,))
D = ImageDraw.Draw(sheet)

def label(x, y, s, px=26, color=SUB, bold=False):
    D.text((x, y), s, font=font(px, bold), fill=color + (255,))

def heading(x, y, s):
    label(x, y, s, 30, MUT, bold=True)

PAD = 80
# title
label(PAD, 54, 'NOOP', 64, TEXT, bold=True)
label(PAD + 200, 78, 'Brand Pack', 34, SUB)
label(PAD, 132, 'Light bento  ·  paper and the three score colours', 24, MUT)
D.line([(PAD, 186), (W - PAD, 186)], fill=HAIR + (255,), width=2)

y = 220
# banner
heading(PAD, y, 'SUBREDDIT BANNER  ·  1920 × 384'); y += 44
ban = Image.open(f'{SRC}/subreddit-banner-1920x384.png').convert('RGBA')
bw = W - 2 * PAD; bh = int(bw * ban.height / ban.width)
sheet.alpha_composite(ban.resize((bw, bh), Image.LANCZOS), (PAD, y))
D.rectangle([PAD, y, PAD + bw, y + bh], outline=HAIR + (255,), width=2)
y += bh + 56

# row: app icon, avatar (circle), favicons
heading(PAD, y, 'APP ICON  ·  SUBREDDIT AVATAR  ·  FAVICONS'); y += 44
icon = Image.open(f'{SRC}/icon-1024.png').convert('RGBA').resize((300, 300), Image.LANCZOS)
sheet.alpha_composite(icon, (PAD, y))
label(PAD, y + 312, 'App icon  ·  1024', 22, MUT)
# avatar in circle crop (preview Reddit)
av = Image.open(f'{SRC}/subreddit-icon-256.png').convert('RGBA').resize((300, 300), Image.LANCZOS)
mask = Image.new('L', (300, 300), 0); ImageDraw.Draw(mask).ellipse([0, 0, 300, 300], fill=255)
ax = PAD + 360
sheet.paste(av, (ax, y), mask)
D.ellipse([ax, y, ax + 300, y + 300], outline=HAIR + (255,), width=2)
label(ax, y + 312, 'Avatar  ·  256  (circle)', 22, MUT)
# favicons
fx = ax + 360
for i, s in enumerate((48, 32, 16)):
    fv = Image.open(f'{SRC}/favicon-{s}.png').convert('RGBA')
    yy = y + i * 70
    sheet.alpha_composite(fv.resize((s, s), Image.LANCZOS), (fx, yy))
    label(fx + 70, yy + s // 2 - 12, f'{s}px', 22, MUT)
# transparent mark on a white chip
mk = Image.open(f'{SRC}/mark-transparent-1024.png').convert('RGBA').resize((220, 220), Image.LANCZOS)
chip = fx + 260
D.rounded_rectangle([chip, y + 40, chip + 220, y + 260], 18, fill=hx('#FFFFFF') + (255,))
sheet.alpha_composite(mk, (chip, y + 40))
label(chip, y + 272, 'Mark on white', 22, MUT)
y += 360

# wordmark lockup
heading(PAD, y, 'WORDMARK LOCKUP'); y += 44
lk = Image.open(f'{SRC}/wordmark-lockup-paper.png').convert('RGBA')
lw = W - 2 * PAD; lh = int(lw * lk.height / lk.width)
sheet.alpha_composite(lk.resize((lw, lh), Image.LANCZOS), (PAD, y))
D.rectangle([PAD, y, PAD + lw, y + lh], outline=HAIR + (255,), width=2)
y += lh + 56

# OG + palette side by side
heading(PAD, y, 'SOCIAL / OG  ·  1200 × 630'); y += 44
og = Image.open(f'{SRC}/og-social-1200x630.png').convert('RGBA')
ow = 760; oh = int(ow * og.height / og.width)
sheet.alpha_composite(og.resize((ow, oh), Image.LANCZOS), (PAD, y))
D.rectangle([PAD, y, PAD + ow, y + oh], outline=HAIR + (255,), width=2)

# palette swatches (right column)
px0 = PAD + ow + 50
heading(px0, y - 44, 'PALETTE')
swatches = [
    ('#E0743A', 'Charge'), ('#7F73DE', 'Effort'), ('#4FB282', 'Rest'),
    ('#F4F2EE', 'Paper'), ('#FFFFFF', 'Tile'), ('#141312', 'Dark sheet'),
    ('#1D1B18', 'Ink'), ('#57524B', 'Text 2'), ('#E6E1D9', 'Hairline'),
]
sw = 70; gap = 16; cols = 3
for i, (hexv, name) in enumerate(swatches):
    r, c = divmod(i, cols)
    sx = px0 + c * (sw + 130)
    sy = y + r * (sw + 34)
    D.rounded_rectangle([sx, sy, sx + sw, sy + sw], 12, fill=hx(hexv) + (255,), outline=HAIR + (255,), width=1)
    label(sx + sw + 12, sy + 8, name, 20, TEXT)
    label(sx + sw + 12, sy + 36, hexv.upper(), 18, MUT)
# type sample
ty = y + 3 * (sw + 34) + 14
label(px0, ty, 'Helvetica Neue', 30, TEXT, bold=True)
label(px0, ty + 42, 'Offline. On-device. Yours.', 24, SUB)
label(px0, ty + 78, 'AaBbCc 0123 — recovery · strain', 20, MUT)
y += oh + 50

D.line([(PAD, y), (W - PAD, y)], fill=HAIR + (255,), width=2)
label(PAD, y + 18, 'All assets → ~/Downloads/noop-brand/', 22, MUT)
label(PAD, y + 50, 'Mark: the open ring in Charge, Effort and Rest, an ink core, on paper.', 22, SUB)

out = f'{SRC}/contact-sheet.png'
sheet.convert('RGB').save(out)
print('wrote', out, sheet.size)
