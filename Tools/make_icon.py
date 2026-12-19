#!/usr/bin/env python3
"""NOOP app icon, light bento.

The brand mark (an open ring from 12 o'clock, clockwise, and a core dot) on the paper sheet. The ring is
split in three, one arc per score: Charge peach, Effort lavender, Rest green. Colours match StrandPalette.

Writes straight into the asset catalogs:
  iOS  AppIcon: light (paper, opaque), dark (transparent, the system draws the dark backdrop) and tinted
       (greyscale on transparent, the system applies the tint).
  Mac  AppIcon: the mark on a rounded paper tile inside Apple's 824/1024 grid, every size.
  Watch AppIcon: the dark variant on the watch's warm near-black sheet (the watch is always dark; watchOS
       crops it to a circle).

Usage: python3 Tools/make_icon.py        (PIL only)
"""
import math, os
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
IOS = os.path.join(ROOT, 'StrandiOS/Resources/Assets.xcassets/AppIcon.appiconset')
MAC = os.path.join(ROOT, 'Strand/Resources/Assets.xcassets/AppIcon.appiconset')
WATCH = os.path.join(ROOT, 'NOOPWatch/Assets.xcassets/AppIcon.appiconset')

def hx(h): h = h.lstrip('#'); return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))

PAPER = hx('#F4F2EE')
NIGHT = hx('#141312')
LIGHT = dict(arcs=[hx('#E0743A'), hx('#7F73DE'), hx('#4FB282')], dot=hx('#1D1B18'))
DARK = dict(arcs=[hx('#E99060'), hx('#ACA3F2'), hx('#6CCB97')], dot=PAPER)
TINT = dict(arcs=[hx('#FFFFFF'), hx('#C8C8C8'), hx('#9A9A9A')], dot=hx('#FFFFFF'))

SS = 4  # supersample


def mark(layer, cx, cy, scale, colours):
    """The ring in three arcs plus the dot, drawn into `layer` (RGBA) around (cx, cy)."""
    d = ImageDraw.Draw(layer)
    radius, stroke, dot = 0.27 * scale, 0.085 * scale, 0.095 * scale
    sweep, gap = 0.83, 0.075            # the open ring, and the space between arcs (in turns)
    third = (sweep - 2 * gap) / 3
    for i, col in enumerate(colours['arcs']):
        start = i * (third + gap)
        steps = 900
        for s in range(steps + 1):
            turn = start + third * s / steps
            a = turn * 2 * math.pi - math.pi / 2
            x, y = cx + radius * math.cos(a), cy + radius * math.sin(a)
            r = stroke / 2
            d.ellipse([x - r, y - r, x + r, y + r], fill=col + (255,))
    d.ellipse([cx - dot, cy - dot, cx + dot, cy + dot], fill=colours['dot'] + (255,))


def render(S, ring_scale=1.0):
    """The light icon at S px, opaque. ring_scale shrinks the mark, for circle crops."""
    W = S * SS
    img = Image.new('RGBA', (W, W), PAPER + (255,))
    mark(img, W / 2, W / 2, W * ring_scale, LIGHT)
    return img.resize((S, S), Image.LANCZOS).convert('RGB')


def ios(colours):
    """A dark or tinted variant: the mark on transparent, the system draws the backdrop."""
    W = 1024 * SS
    img = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    mark(img, W / 2, W / 2, W, colours)
    return img.resize((1024, 1024), Image.LANCZOS)


def watch():
    """The dark variant on the near-black sheet, opaque."""
    W = 1024 * SS
    img = Image.new('RGBA', (W, W), NIGHT + (255,))
    mark(img, W / 2, W / 2, W, DARK)
    return img.resize((1024, 1024), Image.LANCZOS).convert('RGB')


def mac():
    W = 1024 * SS
    img = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    inset, size, corner = 100 * SS, 824 * SS, 185 * SS
    box = [inset, inset, inset + size, inset + size]
    shadow = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([box[0], box[1] + 12 * SS, box[2], box[3] + 12 * SS],
                                             corner, fill=(0, 0, 0, 70))
    img = Image.alpha_composite(img, shadow.filter(ImageFilter.GaussianBlur(14 * SS)))
    tile = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    ImageDraw.Draw(tile).rounded_rectangle(box, corner, fill=PAPER + (255,))
    img = Image.alpha_composite(img, tile)
    mark(img, W / 2, W / 2, size, LIGHT)
    return img.resize((1024, 1024), Image.LANCZOS)


if __name__ == '__main__':
    render(1024).save(os.path.join(IOS, 'icon_1024.png'))
    ios(DARK).save(os.path.join(IOS, 'icon_1024_dark.png'))
    ios(TINT).save(os.path.join(IOS, 'icon_1024_tinted.png'))
    big = mac()
    for pt in (16, 32, 128, 256, 512):
        for scale in (1, 2):
            px = pt * scale
            name = f'icon_{pt}x{pt}' + ('@2x' if scale == 2 else '') + '.png'
            big.resize((px, px), Image.LANCZOS).save(os.path.join(MAC, name))
    watch().save(os.path.join(WATCH, 'AppIcon1024.png'))
    print('wrote iOS light/dark/tinted, the Mac icon sizes and the watch icon')
