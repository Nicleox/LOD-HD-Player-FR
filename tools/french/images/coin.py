"""Dessine le coin coupé de la carte de sauvegarde pour les menus HD : src/main/resources/menus/save-card-corner.png.

Le module de menus HD du pack 4K décale trois des quatre morceaux de ce coin, et le cadre est troué. Le nôtre prend leur place
(legend/game/inventory/SaveCardCorner.java). Forme et couleurs relevées sur la planche d'interface des disques : une baguette,
une bande claire, puis un filet sombre à l'extérieur. La baguette a les largeurs de celle du module, pour que les deux se raccordent.

    python coin.py
"""
from pathlib import Path

import numpy as np
from PIL import Image

SORTIE = Path(__file__).resolve().parents[3] / 'src/main/resources/menus/save-card-corner.png'
# Comme dans SaveCardCorner.java
ECHELLE, COTE = 16, 32
FINESSE = 4
# Couleurs de la palette de l'interface, de la plus sombre à la plus claire
C4, C5, C6, C7, C9, C14 = ((115, 74, 49), (123, 82, 49), (131, 90, 57), (148, 98, 65), (164, 115, 74), (180, 148, 90))


def courbe(a, b, c, n=24):
    t = np.linspace(0, 1, n)[:, None]
    return (1 - t) ** 2 * np.array(a) + 2 * t * (1 - t) * np.array(b) + t * t * np.array(c)


def distance(points, x, y):
    d = np.full(x.shape, 1e9)
    for (x0, y0), (x1, y1) in zip(points[:-1], points[1:]):
        dx, dy = x1 - x0, y1 - y0
        t = np.clip(((x - x0) * dx + (y - y0) * dy) / (dx * dx + dy * dy), 0, 1)
        d = np.minimum(d, np.hypot(x - x0 - t * dx, y - y0 - t * dy))
    return d


def principal():
    n = COTE * ECHELLE * FINESSE
    y, x = (np.mgrid[:n, :n] + .5) / (ECHELLE * FINESSE)
    baguette = np.concatenate([[(40., 1.), (32.5, 1.)], courbe((32., 1.), (30., 1.), (29., 2.)), courbe((2., 29.), (1., 30.), (1., 32.)), [(1., 32.5), (1., 40.)]])
    d = distance(baguette, x, y)
    dehors = (31 - x - y) / 2 ** .5      # distance à la baguette, vers le coin de l'image
    image = np.zeros((n, n, 4))

    def peindre(zone, couleur):
        image[zone] = (*couleur, 255)

    peindre((dehors > 0) & (dehors < 4.3), C14)
    peindre((dehors > 3.55) & (dehors < 4.75), C6)
    for largeur, couleur in ((2., C4), (1.65, C9), (1.21, C7), (.84, C5), (.35, C4)):
        peindre(d < largeur / 2, couleur)
    # Moyenne en tenant compte de la transparence, sinon les bords noircissent
    blocs = image.reshape(n // FINESSE, FINESSE, n // FINESSE, FINESSE, 4)
    alpha = blocs[..., 3:].mean((1, 3))
    couleur = (blocs[..., :3] * blocs[..., 3:]).mean((1, 3)) / np.maximum(alpha, 1e-6)
    SORTIE.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(np.concatenate([np.where(alpha > 0, couleur, C14), alpha], 2).round().astype(np.uint8), 'RGBA').save(SORTIE, optimize=True)


if __name__ == '__main__':
    principal()
