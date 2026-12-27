"""Draw the names of the regions for the top left corner of the world map: regions.png (Simplified) and regions-tw.png (Traditional) in
src/main/resources/chinese. One below the other, in the order of the regions' numbers.

On the discs they are part of one picture, in low resolution and only in Simplified. Nothing is copied from it: everything is drawn from the
font, in the same place and the same style: slanted white characters with a dark edge and a blue shadow, and a line below. One pixel of the
game is SCALE pixels here. Made with LXGW WenKai GB Medium 1.530 (https://github.com/lxgw/LxgwWenKaiGB, SIL Open Font License 1.1) and
Pillow 13. The font itself is not part of this project.

    python region_names.py <LXGWWenKaiGB-Medium.ttf>
"""
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont

RESOURCES = Path(__file__).resolve().parents[2] / 'src/main/resources/chinese'
# Same as in ChineseRegionName
SCALE = 8
CELL = 128, 24

NAMES = [
    ('塞尔迪奥南部', '塞爾迪奧南部'),
    ('塞尔迪奥北部', '塞爾迪奧北部'),
    ('迪贝洛亚', '迪貝洛亞'),
    ('伊莉莎湾', '伊莉莎灣'),
    ('蜜鲁·谢索', '蜜魯·謝索'),
    ('格洛尼亚诺', '格洛尼亞諾'),
    ('死亡沙漠', '死亡沙漠'),
    ('安地列斯', '安地列斯'),
]

UNIT = SCALE * 4
SIZE = 14.6
PITCH = 17
DOT = 6  # The dot takes up less room than a character
LEFT = 2
MIDDLE = 8.4
SLANT = 0.2
BOLDER = 0.12
EDGE = 0.55
SHADOW = 2.4, 0.3
LINE = 1, 16, 17, 18  # Left, dark row, light row, end

WHITE, DARK, BLUE, GREY = (255, 255, 255), (16, 16, 16), (0, 0, 120), (214, 214, 214)


def draw(name, font):
    size = CELL[0] * UNIT, CELL[1] * UNIT
    # The same line for all names, whatever their characters look like
    _, top, _, bottom = font.getbbox('国', anchor='ls')
    baseline = MIDDLE * UNIT - (top + bottom) / 2

    def shape(stroke):
        image = Image.new('L', size)
        pen = ImageDraw.Draw(image)
        x = LEFT
        for character in name:
            width = DOT if character == '·' else PITCH
            pen.text(((x + width / 2) * UNIT, baseline), character, font=font, anchor='ms', fill=255, stroke_width=round(stroke * UNIT))
            x += width
        # Upright at the middle, further right above it
        return image.transform(size, Image.Transform.AFFINE, (1, SLANT, -SLANT * MIDDLE * UNIT, 0, 1, 0), Image.Resampling.BICUBIC), x

    ink, end = shape(BOLDER)
    edge, _ = shape(BOLDER + EDGE)
    shadow = ImageChops.offset(edge, round(SHADOW[0] * UNIT), round(SHADOW[1] * UNIT))

    left, dark, light, below = LINE
    end = round(end + 1)
    lines = [Image.new('L', size), Image.new('L', size)]
    ImageDraw.Draw(lines[0]).rectangle((left * UNIT, dark * UNIT, end * UNIT - 1, light * UNIT - 1), fill=255)
    ImageDraw.Draw(lines[1]).rectangle((left * UNIT, light * UNIT, end * UNIT - 1, below * UNIT - 1), fill=255)

    result = Image.new('RGB', size, BLUE)
    alpha = shadow
    for colour, mask in ((DARK, lines[0]), (GREY, lines[1]), (DARK, edge), (WHITE, ink)):
        result.paste(colour, (0, 0), mask)
        alpha = ImageChops.lighter(alpha, mask)

    box = alpha.getbbox()
    if box[0] < UNIT // 2 or box[1] < UNIT // 4 or box[2] > size[0] - UNIT // 2 or box[3] > size[1] - UNIT:
        raise SystemExit(f'{name} is too large: {[value / UNIT for value in box]}')

    # The colour next to the transparent parts must not be mixed with that of the empty ones
    result = result.convert('RGBA')
    result.putalpha(alpha)
    return result.reduce(UNIT // SCALE)


if __name__ == '__main__':
    font = ImageFont.truetype(sys.argv[1], round(SIZE * UNIT), layout_engine=ImageFont.Layout.BASIC)
    for script, suffix in enumerate(('', '-tw')):
        sheet = Image.new('RGBA', (CELL[0] * SCALE, len(NAMES) * CELL[1] * SCALE))
        for index, names in enumerate(NAMES):
            sheet.paste(draw(names[script], font), (0, index * CELL[1] * SCALE))
        sheet.save(RESOURCES / f'regions{suffix}.png', optimize=True)
        print(sheet.size)
