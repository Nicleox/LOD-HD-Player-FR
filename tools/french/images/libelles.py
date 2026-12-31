"""Dessine les libellés français des menus HD : src/main/resources/french/menus/labels.png et labels.tsv.

Le module de menus HD du pack 4K écrit ces neuf mots en anglais. Les nôtres prennent leur place (legend/game/inventory/FrenchLabels.java).
Les positions viennent de la planche d'interface des disques français, la police est Liberation Serif (licence OFL).

    python libelles.py [LiberationSerif-Regular.ttf]
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

SORTIE = Path(__file__).resolve().parents[3] / 'src/main/resources/french/menus'
POLICE = '/usr/share/fonts/truetype/liberation/LiberationSerif-Regular.ttf'
# Comme dans FrenchLabels.java
ECHELLE, LARGEUR, HAUTEUR, MARGE = 12, 48, 24, 4
# Hauteur des majuscules et ligne de base, pour un mot seul puis pour deux lignes, plus serrées à cause de l'accent.
UNE, DEUX = (7.4, (7.7,)), (6.0, (6.4, 15.6))
# (u, v, largeur, hauteur) de la case sur la planche, puis pour chaque ligne : texte, début et fin en pixels
LIBELLES = [
    ((80, 120, 40, 8), [('NIV suiv.', 1, 38)]),
    ((56, 144, 32, 8), [('DÉG%', 1, 31)]),
    ((128, 136, 32, 16), [('Corps', 3, 27)]),
    ((160, 136, 32, 16), [('Équip.', 1, 30)]),
    ((224, 136, 31, 16), [('Magie', 1, 29)]),
    ((184, 152, 32, 8), [('Nom', 1, 25)]),
    ((216, 152, 32, 8), [('AJ.', 5, 20)]),
    ((104, 160, 24, 16), [('P.', 0, 8), ('Étoile', 0, 23)]),
    ((184, 168, 32, 8), [('VIT.', 0, 23)]),
]


def ligne(police, texte, largeur, capitale):
    """Le mot en grand, puis ramené à la largeur voulue. Rend l'image et la hauteur au-dessus de la ligne de base."""
    x0, y0, x1, y1 = police.getbbox(texte, anchor='ls')
    image = Image.new('L', (x1 - x0, y1 - y0))
    ImageDraw.Draw(image).text((-x0, -y0), texte, 255, font=police, anchor='ls')
    echelle = capitale * ECHELLE / -police.getbbox('H', anchor='ls')[1]
    return image.resize((round(largeur * ECHELLE), max(1, round(image.height * echelle))), Image.LANCZOS), round(-y0 * echelle)


def principal(police=POLICE):
    police = ImageFont.truetype(police, 400)
    planche = Image.new('L', (LARGEUR * ECHELLE * 3, HAUTEUR * ECHELLE * -(-len(LIBELLES) // 3)))
    for i, (_, lignes) in enumerate(LIBELLES):
        case = Image.new('L', (LARGEUR * ECHELLE, HAUTEUR * ECHELLE))
        capitale, bases = DEUX if len(lignes) > 1 else UNE
        for (texte, debut, fin), base in zip(lignes, bases):
            image, dessus = ligne(police, texte, fin - debut, capitale)
            case.paste(255, (round((MARGE + debut) * ECHELLE), round((MARGE + base) * ECHELLE) - dessus), image)
        planche.paste(case, (i % 3 * case.width, i // 3 * case.height))
    SORTIE.mkdir(parents=True, exist_ok=True)
    Image.merge('LA', (Image.new('L', planche.size, 255), planche)).save(SORTIE / 'labels.png', optimize=True)
    texte = '# u, v, largeur et hauteur sur la planche des menus, puis le mot. Écrit par tools/french/images/libelles.py\n'
    texte += ''.join('\t'.join([*map(str, case), ' '.join(t for t, _, _ in lignes)]) + '\n' for case, lignes in LIBELLES)
    (SORTIE / 'labels.tsv').write_text(texte, encoding='utf-8', newline='\n')


if __name__ == '__main__':
    principal(*sys.argv[1:])
