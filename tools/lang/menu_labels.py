"""Draw the numbers and labels of the menus: labels.png (Simplified) and labels-tw.png (Traditional) in src/main/resources/chinese,
and labels.tsv, which says what each of them replaces.

In the game they are pieces of one picture from the discs, in low resolution and in English. Each piece is known by its place there
(left, top, width, height). Nothing is copied from that picture: everything is drawn from the fonts. One pixel of the game is SCALE
pixels here. Each label has a cell with room around the piece, since the words don't have the same size. White, with smooth edges
in the alpha channel. ChineseLabels colours them.

Made with Noto Serif SC Bold (numbers and Latin letters, https://github.com/notofonts/noto-cjk) and LXGW WenKai GB Medium 1.530 (Chinese,
https://github.com/lxgw/LxgwWenKaiGB), both SIL Open Font License 1.1, and Pillow 13. The fonts themselves are not part of this project.

    python menu_labels.py <NotoSerifSC-Bold.otf> <LXGWWenKaiGB-Medium.ttf>
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

RESOURCES = Path(__file__).resolve().parents[2] / 'src/main/resources/chinese'
# Same as in ChineseLabels
SCALE = 10
COLUMNS = 6
CELL = 60, 28
ORIGIN = 6, 6  # Where the piece starts in its cell

OVERSAMPLE = 4
MIDDLE = 4  # Middle of the capital letters and numbers
LATIN = 9.8
CHINESE = 9.6
BOLDER = 0.16  # Added around the Chinese characters, which are thinner than the numbers
SMALL = 8.4

LEFT, CENTRE = 'l', 'm'


def labels():
    """Piece, Simplified, Traditional, size, x, y of the middle, alignment"""
    result = []

    def add(piece, simplified, traditional=None, size=None, x=0.5, y=MIDDLE, align=LEFT):
        latin = simplified.isascii()
        result.append((piece, simplified, traditional or simplified, size or (LATIN if latin else CHINESE), x, y, align))

    def centred(piece, x, *words, **options):
        add(piece, *words, x=x, align=CENTRE, **options)

    for digit in range(10):
        centred((128 + digit * 8, 176, 8, 8), 3.2, str(digit))
    centred((208, 176, 8, 8), 3, ':')
    centred((216, 176, 8, 8), 3, '/')
    centred((224, 176, 8, 8), 4, '%', size=8)
    centred((136, 184, 8, 8), 2.5, '-')

    # Status, additions
    centred((128, 136, 32, 16), 14, '身体', '身體')
    centred((160, 136, 32, 16), 15, '装备', '裝備')
    centred((128, 152, 32, 8), 14, '合计', '總計')
    centred((192, 136, 32, 16), 15, '龙骑士', '龍騎士')
    centred((224, 136, 31, 16), 15.5, '魔法')
    centred((184, 152, 32, 8), 15.5, '名称', '名稱')
    centred((216, 152, 32, 8), 13.5, '连击', '連擊')
    centred((56, 144, 32, 8), 16, '伤害%', '傷害%', size=SMALL)
    centred((80, 120, 40, 8), 19.5, '下一级', '下一級')
    centred((88, 176, 32, 16), 13.5, '龙魂', '龍魂', y=8)
    add((56, 168, 24, 8), '攻击', '攻擊')
    add((80, 168, 24, 8), '防御', '防禦')
    add((0, 176, 32, 8), '魔攻')
    add((32, 176, 32, 8), '魔防')
    add((184, 168, 32, 8), '速度')
    add((0, 184, 40, 8), '攻击命中', '攻擊命中', size=SMALL)
    add((128, 128, 40, 8), '魔法命中', size=SMALL)
    add((40, 184, 32, 8), '攻击回避', '攻擊迴避', size=SMALL)
    add((168, 128, 32, 8), '魔法回避', '魔法迴避', size=SMALL)

    # Characters, saves, main menu, shops
    add((48, 160, 16, 8), 'LV')
    add((64, 160, 24, 8), "D'LV")
    add((0, 168, 16, 8), 'HP')
    add((16, 168, 16, 8), 'MP')
    add((88, 160, 16, 8), 'SP')
    add((32, 168, 24, 8), 'EXP')
    # A bit to the left, since the dragoon spirits follow right after
    add((0, 160, 32, 8), '金钱', '金錢', size=SMALL, x=-3)
    add((32, 160, 16, 8), '龙魂', '龍魂', size=7.8, x=-3)
    centred((104, 160, 24, 16), 12, '许愿石', '許願石', size=SMALL, y=8)
    centred((192, 160, 32, 8), 15.5, '菜单', '選單')
    add((224, 160, 31, 8), '道具')
    # "Don't Select" is in two pieces, one below the other. The second one stays empty.
    centred((128, 80, 48, 16), 26, '不可更换', '不可更換', size=11, y=14)
    centred((176, 80, 64, 16), 0, ' ')
    return result


def draw(entries, traditional, serif, chinese):
    rows = -(-len(entries) // COLUMNS)
    unit = SCALE * OVERSAMPLE
    sheet = Image.new('L', (COLUMNS * CELL[0] * SCALE, rows * CELL[1] * SCALE))

    for index, (piece, simplified, other, size, x, y, align) in enumerate(entries):
        text = other if traditional else simplified
        font = ImageFont.truetype(str(serif if text.isascii() else chinese), round(size * unit), layout_engine=ImageFont.Layout.BASIC)
        cell = Image.new('L', (CELL[0] * unit, CELL[1] * unit))
        # The same line for all words, whatever their characters look like
        _, top, _, bottom = font.getbbox('H' if text.isascii() else '国', anchor='ls')
        baseline = (ORIGIN[1] + y) * unit - (top + bottom) / 2
        ImageDraw.Draw(cell).text(((ORIGIN[0] + x) * unit, baseline), text, font=font, anchor=align + 's', fill=255,
                                  stroke_width=0 if text.isascii() else BOLDER * unit)
        box = cell.getbbox()
        if box and (box[0] < unit or box[1] < unit or box[2] > (CELL[0] - 1) * unit or box[3] > (CELL[1] - 1) * unit):
            raise SystemExit(f'{text} is too large for its cell')
        sheet.paste(cell.reduce(OVERSAMPLE), (index % COLUMNS * CELL[0] * SCALE, index // COLUMNS * CELL[1] * SCALE))

    return sheet


if __name__ == '__main__':
    table = labels()
    for suffix in ('', '-tw'):
        picture = draw(table, bool(suffix), Path(sys.argv[1]), Path(sys.argv[2]))
        white = Image.merge('LA', (Image.new('L', picture.size, 255), picture))
        white.save(RESOURCES / f'labels{suffix}.png', optimize=True)
        print(white.size)
    lines = ['# Made by tools/lang/menu_labels.py: left, top, width, height of the piece that each cell of labels.png replaces']
    lines += ['\t'.join(map(str, entry[0])) for entry in table]
    (RESOURCES / 'labels.tsv').write_text('\n'.join(lines) + '\n', encoding='utf-8', newline='\n')
