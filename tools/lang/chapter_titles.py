"""Draw the titles of the chapters in Traditional Chinese: titles-tw.png in src/main/resources/chinese.

On the discs they are only in Simplified. Each one is six pictures, sharp and then more and more blurred, which the game shows one after
another. ChineseChapterTitles puts these in their place, so that the game animates them as always. One column for each chapter, one row for
each picture, in the size of the originals. The brightness is that of the letters, 0 is transparent. The numbers of the chapters are the same
in both scripts. Nothing is copied from the discs: made with Noto Serif SC Bold (https://github.com/notofonts/noto-cjk, SIL Open Font License
1.1) and Pillow 13. The font itself is not part of this project.

    python chapter_titles.py <NotoSerifSC-Bold.otf>
"""
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

RESOURCES = Path(__file__).resolve().parents[2] / 'src/main/resources/chinese'
# Same as in ChineseChapterTitles
CELL = 256, 61
BLUR = [0, 0.8, 1.4, 1.9, 2.5, 3.2]

# Simplified, Traditional, and the left and right ends of the title in its picture
TITLES = [
    [('塞尔迪奥争乱', '塞爾迪奧爭亂', 33, 223)],
    [('银色阴影', '銀色陰影', 54, 196)],
    [('命运与魂', '命運與魂', 55, 197)],
    [('不沉之月', '不沉之月', 2, 100), ('无尽命运', '無盡命運', 153, 254)],
]

UNIT = 8
TOP, BOTTOM = 10, 52
WIDTH = 29  # Of a character. They are higher than they are wide.
EDGE = 0.8
DARK = 26  # Brightness of the edge


def draw(parts, font):
    size = CELL[0] * UNIT, CELL[1] * UNIT
    ink = Image.new('L', size)
    for _, title, left, right in parts:
        width = min(WIDTH, (right - left) / len(title))
        step = (right - left - width) / (len(title) - 1)
        for index, character in enumerate(title):
            box = font.getbbox('國', anchor='ls')
            character_size = round(font.size * 1.1), box[3] - box[1]
            cell = Image.new('L', character_size)
            ImageDraw.Draw(cell).text((character_size[0] / 2, -box[1]), character, font=font, anchor='ms', fill=255)
            cell = cell.crop((round(font.size * 0.05), 0, round(font.size * 1.05), character_size[1]))
            cell = cell.resize((round(width * UNIT), (BOTTOM - TOP) * UNIT), Image.Resampling.LANCZOS)
            ink.paste(cell, (round((left + index * step) * UNIT), TOP * UNIT), cell)

    edge = ink.filter(ImageFilter.GaussianBlur(EDGE * UNIT / 2)).point(lambda value: DARK if value > 40 else 0)
    ink, edge = ink.reduce(UNIT), edge.reduce(UNIT)
    return [ImageChops.lighter(ink, edge) if blur == 0 else ink.filter(ImageFilter.GaussianBlur(blur)) for blur in BLUR]


if __name__ == '__main__':
    font = ImageFont.truetype(sys.argv[1], 400, layout_engine=ImageFont.Layout.BASIC)
    sheet = Image.new('L', (len(TITLES) * CELL[0], len(BLUR) * CELL[1]))
    for column, parts in enumerate(TITLES):
        for row, picture in enumerate(draw(parts, font)):
            sheet.paste(picture, (column * CELL[0], row * CELL[1]))
    sheet.save(RESOURCES / 'titles-tw.png', optimize=True)
    print(sheet.size)
