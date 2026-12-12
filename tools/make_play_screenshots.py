"""Composes the Google Play screenshots from the screenshot tests' golden images (#63).

The shots and their captions are the table in docs/play-listing/screenshots.md, between the
`shots:start` and `shots:end` markers: that table is the only list, this script only reads it.

Each shot becomes a 1080 x 1920 (9:16) PNG without alpha, which Play takes for phones and for 7"
and 10" tablets and which is big enough for Play's recommendations. The golden image is cropped
(`keyboard`: the empty window above the keyboard is cut off), scaled into the canvas with rounded
corners, and, with --lang, a caption band is drawn above it (at most 1/6 of the height; Play asks
that a tagline take at most 20%). Nothing here is committed: the images go to build/, which git
ignores.

Usage (needs Pillow, like tools/make_launcher_icon.py):
  python tools/make_play_screenshots.py                          # no captions
  python tools/make_play_screenshots.py --lang en --font NotoSans-Regular.ttf
  python tools/make_play_screenshots.py --lang ru --font NotoSans-Regular.ttf
  python tools/make_play_screenshots.py --lang he --font NotoSansHebrew-Regular.ttf

A Hebrew caption needs Pillow built with libraqm (right-to-left shaping); without it the script
stops instead of drawing the letters in the wrong order.

Writes build/play-screenshots/<lang or none>/<set>/NN-<name>.png, <set> being phone, tablet7 or tablet10.
"""
import argparse
import os
import re
import sys

from PIL import Image, ImageDraw, ImageFont, features

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GOLDENS = os.path.join(ROOT, 'app', 'src', 'test', 'screenshots')
PLAN = os.path.join(ROOT, 'docs', 'play-listing', 'screenshots.md')
OUT = os.path.join(ROOT, 'build', 'play-screenshots')

WIDTH, HEIGHT = 1080, 1920          # 9:16, the minimum Play's recommendations ask for
MARGIN = 48
BAND = 320                          # caption band: 1/6 of the height, under Play's 20%
CORNER = 36
BACKGROUND = (0x13, 0x22, 0x29)     # the launcher icon's background (docs/brand/README.md)
CAPTION = (0xE2, 0xE2, 0xD8)        # the icon's light key face
CAPTION_SIZES = (72, 64, 56, 48)    # the largest that fits in two lines wins
EMPTY_DIFF = 6                      # a row is part of the empty window while every pixel is this close to its colour
LANGS = ('en', 'ru', 'he')
SETS = ('phone', 'tablet7', 'tablet10')


def read_plan(path):
    """The rows of the shots table: dicts with set, golden, crop and one caption per language."""
    with open(path, encoding='utf-8') as f:
        text = f.read()
    block = re.search(r'<!-- shots:start -->(.*?)<!-- shots:end -->', text, re.S)
    if not block:
        sys.exit(f'{path}: no shots:start / shots:end markers')
    rows = []
    for line in block.group(1).splitlines():
        cells = [c.strip() for c in line.strip().strip('|').split('|')]
        if len(cells) != 7 or not cells[0].isdigit():
            continue                 # the header, the separator and blank lines
        number, shot_set, golden, crop, *captions = cells
        golden = golden.strip('`')
        if shot_set not in SETS or crop not in ('keyboard', 'full'):
            sys.exit(f'{path}: shot {number}: set must be one of {SETS}, crop keyboard or full')
        rows.append({'n': int(number), 'set': shot_set, 'golden': golden, 'crop': crop,
                     'captions': dict(zip(LANGS, captions))})
    if not rows:
        sys.exit(f'{path}: the shots table is empty')
    return rows


def keyboard_top(image):
    """The first row from the top that is not the empty window above the keyboard."""
    rgb = image.convert('RGB')
    empty = rgb.getpixel((0, 0))
    for y in range(rgb.height):
        row = rgb.crop((0, y, rgb.width, y + 1))
        lo, hi = zip(*row.getextrema())
        if any(abs(v - e) > EMPTY_DIFF for v, e in zip(lo + hi, empty + empty)):
            return y
    sys.exit('the image is one colour: nothing to crop to')


def corner_mask(size, radius):
    """A mask that rounds the shot's corners."""
    mask = Image.new('L', size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, size[0] - 1, size[1] - 1), radius, fill=255)
    return mask


def fit(image, box_w, box_h):
    scale = min(box_w / image.width, box_h / image.height)
    size = (round(image.width * scale), round(image.height * scale))
    return image.resize(size, Image.LANCZOS)


def wrap(draw, text, font, width, direction):
    """Words into lines no wider than `width`; None when a single word is wider."""
    lines, line = [], ''
    for word in text.split():
        candidate = f'{line} {word}'.strip()
        if draw.textlength(candidate, font=font, direction=direction) <= width:
            line = candidate
            continue
        if not line:
            return None
        lines.append(line)
        line = word
    if line:
        lines.append(line)
    return lines


def draw_caption(canvas, text, font_path, lang):
    direction = 'rtl' if lang == 'he' else None
    draw = ImageDraw.Draw(canvas)
    for size in CAPTION_SIZES:
        font = ImageFont.truetype(font_path, size)
        lines = wrap(draw, text, font, WIDTH - 2 * MARGIN, direction)
        if lines and len(lines) <= 2:
            break
    else:
        sys.exit(f'caption too long for two lines: {text}')
    line_h = round(size * 1.25)
    y = (BAND - line_h * len(lines)) // 2
    for line in lines:
        w = draw.textlength(line, font=font, direction=direction)
        draw.text(((WIDTH - w) / 2, y), line, font=font, fill=CAPTION, direction=direction,
                  language=lang if direction else None)
        y += line_h


def compose(row, lang, font_path):
    source = os.path.join(GOLDENS, *row['golden'].split('/'))
    image = Image.open(source).convert('RGB')
    if row['crop'] == 'keyboard':
        image = image.crop((0, keyboard_top(image), image.width, image.height))
    top = BAND if lang else MARGIN
    shot = fit(image, WIDTH - 2 * MARGIN, HEIGHT - top - MARGIN)
    canvas = Image.new('RGB', (WIDTH, HEIGHT), BACKGROUND)
    x = (WIDTH - shot.width) // 2
    y = top + (HEIGHT - top - MARGIN - shot.height) // 2
    canvas.paste(shot, (x, y), corner_mask(shot.size, CORNER))
    if lang:
        draw_caption(canvas, row['captions'][lang], font_path, lang)
    return canvas


def check_size(image, name):
    """Play's rules for phone and tablet screenshots (Play Console Help, Add preview assets)."""
    w, h = image.size
    if not (1080 <= min(w, h) and max(w, h) <= 3840):
        sys.exit(f'{name}: {w} x {h} is outside 1080..3840 px')
    if w * 16 != h * 9:
        sys.exit(f'{name}: {w} x {h} is not 9:16')
    if image.mode != 'RGB':
        sys.exit(f'{name}: has alpha')


def main():
    parser = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    parser.add_argument('--lang', choices=LANGS, help='draw this language\'s caption above each shot')
    parser.add_argument('--font', help='a TrueType font with the caption\'s letters (needed with --lang)')
    parser.add_argument('--out', default=OUT, help='output folder (default: build/play-screenshots)')
    args = parser.parse_args()
    if args.lang and not args.font:
        sys.exit('--lang needs --font: a font that has the caption\'s letters')
    if args.lang == 'he' and not features.check_feature('raqm'):
        sys.exit('Hebrew captions need Pillow with libraqm (right-to-left text); run without --lang instead')

    out_dir = os.path.join(args.out, args.lang or 'none')
    for row in read_plan(PLAN):
        image = compose(row, args.lang, args.font)
        name = f'{row["n"]:02d}-{row["golden"].replace("/", "-")}'
        check_size(image, name)
        target = os.path.join(out_dir, row['set'], name)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        image.save(target, optimize=True)
        print('wrote', os.path.relpath(target, ROOT).replace('\\', '/'))


if __name__ == '__main__':
    main()
