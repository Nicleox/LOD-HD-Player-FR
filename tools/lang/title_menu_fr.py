"""Draw src/main/resources/french/title_menu.png in the layout of gfx/ui/title_menu.png: words on the left, blurred copies on the right,
and the icons in the last row copied. Prints the word widths for FrenchMenus. Made with Noto Serif Regular (SIL Open Font License 1.1,
https://github.com/notofonts/latin-greek-cyrillic). The font itself is not part of this project.

    python title_menu_fr.py <NotoSerif-Regular.ttf>
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
# New Campaign, Continue, Options, About, Quit, Convert Memcard, Update Available
WORDS = ('Nouvelle partie', 'Continuer', 'Options', '\u00c0 propos', 'Quitter', 'Convertir la carte PS1', 'Mise \u00e0 jour disponible')
ROW, HALF, MARGIN, BASELINE, BLUR = 64, 512, 16, 48, 5
COLOUR = (240, 240, 240)

english = Image.open(ROOT / 'gfx/ui/title_menu.png').convert('RGBA')
menu = Image.new('RGBA', english.size, COLOUR + (0,))
widths = []
for row, word in enumerate(WORDS):
    size = 44
    while ImageFont.truetype(sys.argv[1], size).getlength(word) > HALF - 2 * MARGIN:
        size -= 1
    alpha = Image.new('L', (HALF, ROW))
    ImageDraw.Draw(alpha).text((MARGIN, BASELINE), word, font=ImageFont.truetype(sys.argv[1], size), fill=255, anchor='ls')
    widths.append(alpha.getbbox()[2] + MARGIN)
    shadow = alpha.filter(ImageFilter.GaussianBlur(BLUR)).point(lambda value: min(255, int(value * 1.25)))
    for left, part in ((0, alpha), (HALF, shadow)):
        piece = Image.new('RGBA', part.size, COLOUR + (0,))
        piece.putalpha(part)
        menu.paste(piece, (left, row * ROW))
menu.paste(english.crop((0, 7 * ROW, english.width, 8 * ROW)), (0, 7 * ROW))
menu.save(ROOT / 'src/main/resources/french/title_menu.png', optimize=True)
print('Widths:', widths)
