"""Dessine les 8 titres de régions de la carte du monde, en français, pour launcher/titres.

Le module WarpFX du pack 4K affiche ces titres en anglais. Titres.ps1 met les nôtres à la place sur le PC de l'utilisateur.
Rien n'est repris du pack ni du jeu : les lettres viennent de la police, le reste est tracé ici.
Police : Liberation Serif Bold Italic 2.x (https://github.com/liberationfonts/liberation-fonts, SIL Open Font License 1.1), avec
Pillow 13. La police elle-même ne fait pas partie du projet.

    python titres.py <LiberationSerif-BoldItalic.ttf> [--planche apercu.png]

Format d'une image, celui du module : largeur puis hauteur sur 2 octets chacune (grand-boutiste), puis les pixels RVBA. Compressée en gzip.
"""
import argparse
import gzip
import hashlib
import json
import struct
import zlib
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

SORTIE = Path(__file__).resolve().parents[2] / 'launcher/titres'
NOMS = ['Sud de Serdio', 'Nord de Serdio', 'Tibéroa', "Baie d'Ilissa", 'Mille Séseau', 'Gloriano', 'Frontière de la Mort', 'Ultimesse']
ENTREE = 'seraphim/warp/name{}.rgba'

LARGEUR, HAUTEUR = 1024, 192
# Tout est tracé 4 fois plus grand, puis réduit.
E = 4
TAILLE = LARGEUR * E, HAUTEUR * E
GAUCHE, BASE, FIN_MAX = 22, 118, 968
CORPS, PETIT_CORPS, ESPACE = 130, 104, 26
PETITS_MOTS = {'de', 'la'}
CONTOUR, TRAIT_Y = 4, 137

NUIT, RELIEF, TRAIT = (8, 14, 38), (38, 63, 115), (238, 240, 230)
# Du haut des capitales jusqu'à la ligne de base
DEGRADE = [(0, (255, 251, 232)), (.3, (255, 255, 255)), (.65, (232, 242, 253)), (1, (169, 190, 221))]
OR_CLAIR, OR, OR_SOMBRE, OR_NUIT = (255, 236, 168), (232, 184, 84), (190, 132, 42), (134, 84, 24)


def masque():
    return Image.new('L', TAILLE)


def mots(nom, police):
    """Rend [(mot, police, x)], la fin du texte et l'échelle, réduite si le nom est trop long."""
    def place(k):
        x, suite = GAUCHE * E, []
        for mot in nom.split(' '):
            f = ImageFont.truetype(police, round((PETIT_CORPS if mot in PETITS_MOTS else CORPS) * k * E), layout_engine=ImageFont.Layout.BASIC)
            suite.append((mot, f, x))
            x += f.getlength(mot) + ESPACE * k * E
        return suite, x - ESPACE * k * E

    suite, fin = place(1)
    k = min(1, (FIN_MAX - GAUCHE) * E / (fin - GAUCHE * E))
    if k < 1:
        suite, fin = place(k)
    return suite, fin, k


def lettres(suite, contour):
    m = masque()
    d = ImageDraw.Draw(m)
    for mot, f, x in suite:
        d.text((x, BASE * E), mot, font=f, fill=255, anchor='ls', stroke_width=round(contour * E))
    return m


def trait(fin, marge):
    """Une longue pointe : fine à gauche, un peu plus épaisse au milieu, qui s'arrête au losange."""
    y, g, d, n = TRAIT_Y * E, (GAUCHE - 2) * E, fin, marge * E
    m = masque()
    ImageDraw.Draw(m).polygon([(g - n, y - E * .7 - n), ((g + d) / 2, y - 3 * E - n), (d, y - E - n), (d, y + 2 * E + n), ((g + d) / 2, y + 3 * E + n), (g - n, y + E * .7 + n)], fill=255)
    return m


def degrade(k):
    image = Image.new('RGB', TAILLE)
    d = ImageDraw.Draw(image)
    haut, bas = (BASE - CORPS * k * .68) * E, BASE * E
    for y in range(TAILLE[1]):
        u = min(1, max(0, (y - haut) / (bas - haut)))
        for (a, ca), (b, cb) in zip(DEGRADE, DEGRADE[1:]):
            if u <= b:
                t = (u - a) / (b - a)
                d.line((0, y, TAILLE[0], y), fill=tuple(round(p + (q - p) * t) for p, q in zip(ca, cb)))
                break
    return image


def losange(image, x):
    """Un losange doré à quatre facettes, éclairé d'en haut à gauche, avec un éclat."""
    y, l, h = TRAIT_Y * E, 17 * E, 11 * E
    d = ImageDraw.Draw(image)
    n = CONTOUR * E
    d.polygon([(x - l - n * 1.5, y), (x, y - h - n), (x + l + n * 1.5, y), (x, y + h + n)], fill=NUIT + (255,))
    g, haut, dr, bas, c = (x - l, y), (x, y - h), (x + l, y), (x, y + h), (x - 2 * E, y - E)
    for couleur, a, b in ((OR_CLAIR, g, haut), (OR, haut, dr), (OR_NUIT, dr, bas), (OR_SOMBRE, bas, g)):
        d.polygon([a, b, c], fill=couleur + (255,))
    d.polygon([(c[0] - 5 * E, c[1]), (c[0], c[1] - 3 * E), (c[0] + 5 * E, c[1]), (c[0], c[1] + 3 * E)], fill=(255, 250, 222, 255))


def dessine(nom, police):
    suite, fin, k = mots(nom, police)
    pointe = fin + 10 * E
    encre, bord = lettres(suite, 0), lettres(suite, CONTOUR)
    # Le trait s'interrompt autour des lettres qui descendent.
    ligne, bord_ligne = (ImageChops.subtract(trait(pointe, m), lettres(suite, CONTOUR + 1)) for m in (0, 2))
    tout = ImageChops.lighter(bord, bord_ligne)
    ombre = ImageChops.offset(tout, 5 * E, 6 * E).filter(ImageFilter.GaussianBlur(3 * E)).point(lambda v: v // 2)

    image = Image.new('RGBA', TAILLE, NUIT + (0,))
    image.putalpha(ombre)
    for couleur, m in ((NUIT, ImageChops.offset(lettres(suite, 3), 3 * E, 5 * E)), (RELIEF, ImageChops.offset(encre, 2 * E, 4 * E)), (NUIT, tout), (TRAIT, ligne)):
        image.paste(couleur + (255,), (0, 0), m)
    image.paste(degrade(k), (0, 0), encre)
    losange(image, pointe)

    boite = image.getchannel('A').getbbox()
    if boite[0] < 2 * E or boite[1] < 2 * E or boite[2] > TAILLE[0] - 2 * E or boite[3] > TAILLE[1] - 2 * E:
        raise SystemExit(f'{nom} déborde : {[v / E for v in boite]}')
    return image.resize((LARGEUR, HAUTEUR), Image.Resampling.LANCZOS)


def planche(images):
    """Les 8 titres sur un fond de carte, pour les regarder."""
    p = Image.new('RGB', (2 * LARGEUR, 4 * HAUTEUR), (90, 120, 90))
    for i, image in enumerate(images):
        p.paste(image, (i % 2 * LARGEUR, i // 2 * HAUTEUR), image)
    return p


def ecrit(images, sortie):
    liste = []
    for i, image in enumerate(images):
        octets = struct.pack('>HH', *image.size) + image.tobytes()
        nom = f'name{i}.rgba.gz'
        (sortie / nom).write_bytes(gzip.compress(octets, 9, mtime=0))
        liste.append({'entree': ENTREE.format(i), 'fichier': nom, 'texte': NOMS[i], 'octets': len(octets), 'crc32': f'{zlib.crc32(octets):08x}', 'sha256': hashlib.sha256(octets).hexdigest()})
    (sortie / 'titres.json').write_text(json.dumps({'schema': 1, 'titres': liste}, ensure_ascii=False, indent=2) + '\n', encoding='utf-8', newline='\n')


if __name__ == '__main__':
    a = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    a.add_argument('police', type=Path)
    a.add_argument('--planche', type=Path)
    a = a.parse_args()
    dessins = [dessine(nom, a.police) for nom in NOMS]
    SORTIE.mkdir(parents=True, exist_ok=True)
    ecrit(dessins, SORTIE)
    if a.planche:
        planche(dessins).save(a.planche)
