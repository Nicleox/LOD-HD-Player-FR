"""Dessine l'icône du launcher : icone.py <dossier de sortie>. Tête de dragon originale, tracée ici. Demande Pillow."""
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

COTE = 1024
NUIT, BRAISE, OR, EAU = (22, 26, 66), (214, 74, 58), (255, 206, 112), (112, 240, 222)
# Tracé dans un carré de 512, au format d'un attribut « d » de SVG réduit à M, L, C.
TETE = """M 60 512 C 62 470 70 440 84 412 L 40 398 L 98 366 C 106 338 118 316 134 296 L 88 270 L 160 262
C 172 246 186 232 202 222 C 150 214 92 190 48 142 C 118 158 196 152 252 160 C 226 126 184 84 118 44 C 226 50 316 88 352 158
L 392 160 L 398 190 C 424 204 446 224 460 246 L 486 236 C 492 266 488 290 474 308 C 446 316 420 316 396 310 L 388 338 L 372 306 L 344 312
C 352 336 366 350 388 356 L 398 336 L 412 360 L 446 358 C 436 398 392 420 336 410 C 296 416 276 450 274 512"""
OEIL = 'M 290 236 L 372 214 C 366 246 330 262 290 236'
# Sous 32 pixels : une seule corne, la gueule plus ouverte, un grand œil.
TETE_PETITE = """M 40 512 C 48 380 90 280 170 226 C 120 200 70 150 40 70 C 140 120 280 90 350 160 C 420 180 470 220 490 270
L 476 320 L 330 316 L 440 400 C 400 440 340 440 300 430 C 280 450 272 480 272 512"""
OEIL_PETIT = 'M 262 210 L 372 200 L 360 272 L 270 266'


def courbe(trace):
    mots, points, i = trace.split(), [], 0
    while i < len(mots):
        n = {'M': 1, 'L': 1, 'C': 3}[mots[i]]
        p = [(float(mots[i + 1 + 2 * k]) * 2, float(mots[i + 2 + 2 * k]) * 2) for k in range(n)]
        if n == 1:
            points += p
        else:
            d = points[-1]
            for k in range(1, 33):
                u = k / 32
                points.append(tuple((1 - u) ** 3 * a + 3 * (1 - u) ** 2 * u * b + 3 * (1 - u) * u * u * c + u ** 3 * e for a, b, c, e in zip(d, *p)))
        i += 1 + 2 * n
    return points


def degrade(bas, haut):
    """Du coin bas à gauche au coin haut à droite."""
    image = Image.new('RGB', (64, 64))
    for x in range(64):
        for y in range(64):
            t = (x + 63 - y) / 126
            image.putpixel((x, y), tuple(round(a + (b - a) * t) for a, b in zip(bas, haut)))
    return image.resize((COTE, COTE), Image.BICUBIC)


def forme(points):
    masque = Image.new('L', (COTE, COTE))
    ImageDraw.Draw(masque).polygon(points, fill=255)
    return masque


def dessiner(trace, oeil, lisere):
    cadre = Image.new('L', (COTE, COTE))
    ImageDraw.Draw(cadre).rounded_rectangle((16, 16, COTE - 17, COTE - 17), 220, fill=255)
    image = degrade(NUIT, BRAISE)
    soleil = Image.new('L', (COTE, COTE))
    ImageDraw.Draw(soleil).ellipse((330, 150, 1010, 830), fill=150)
    image.paste(Image.new('RGB', image.size, (255, 150, 78)), mask=soleil.filter(ImageFilter.GaussianBlur(70)))
    tete = forme(courbe(trace))
    # Un liseré de lumière : la tête en or, puis la même un peu décalée vers le bas à gauche en bleu nuit.
    image.paste(degrade((250, 150, 70), OR), mask=tete)
    image.paste(degrade((16, 20, 52), (44, 34, 84)), mask=ImageChops.multiply(tete, ImageChops.offset(tete, -lisere, lisere)))
    image.paste(Image.new('RGB', image.size, EAU), mask=forme(courbe(oeil)))
    image.putalpha(cadre)
    return image


if __name__ == '__main__':
    sortie = Path(sys.argv[1])
    grande, petite = dessiner(TETE, OEIL, 18), dessiner(TETE_PETITE, OEIL_PETIT, 44)
    # La fenêtre du jeu a la même : copie-la dans src/main/resources/french/icon.png.
    grande.resize((64, 64), Image.LANCZOS).save(sortie / 'icone.png', optimize=True)
    images = [(petite if t < 32 else grande).resize((t, t), Image.LANCZOS) for t in (256, 128, 64, 48, 40, 32, 24, 20, 16)]
    images[0].save(sortie / 'icone.ico', sizes=[i.size for i in images], append_images=images[1:])
