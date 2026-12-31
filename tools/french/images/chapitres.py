"""Redessine les titres de chapitres français en huit fois plus grand : src/main/resources/french/chapters.

Chaque lettre de Liberation Serif (licence OFL) est posée dans la case de la même lettre sur les images du disque, qui servent seulement à
mesurer : rien n'en est copié. Le jeu fond six images, de la plus nette à la plus floue ; le flou a été mesuré sur celles du disque.

    python chapitres.py <fichiers extraits>/SECT/DRGN0.BIN [LiberationSerif-Regular.ttf]
"""
import struct
import sys
from itertools import product
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

SORTIE = Path(__file__).resolve().parents[3] / 'src/main/resources/french/chapters'
POLICE = '/usr/share/fonts/truetype/liberation/LiberationSerif-Regular.ttf'
NOMS = ['La Guerre de Serdio', "L'ombre Platine", 'Ames et destin', 'Lune et destin']
DOSSIERS, NOM, NUMERO = 6670, 0, 8
ECHELLE = 8
# De combien épaissir la police, sur 1000 : celle du disque est étroite d'origine, la nôtre est resserrée.
GRAS = {'name': (15, 4), 'number': (8, 3)}
# (rayon du flou en pixels du disque, force)
FLOU = [(0, 1), (.8, 1.05), (1.2, 1.05), (1.5, 1.1), (1.8, 1.15), (2.1, 1.15)]


def lire(archive, dossier, fichier):
    """L'encre d'une image TIM de 4 bits, de 0 à 255. La couleur 1 est la plus claire, 15 la plus sombre, 0 est vide."""
    d = (Path(archive) / str(dossier) / str(fichier)).read_bytes()
    image = 8 + struct.unpack_from('<I', d, 8)[0]
    _, _, w, h = struct.unpack_from('<4H', d, image + 4)
    octets = np.frombuffer(d, 'u1', w * 2 * h, image + 12).reshape(h, w * 2)
    couleurs = np.stack([octets & 15, octets >> 4], -1).reshape(h, w * 4)
    return np.where(couleurs > 0, (32 - couleurs) / 31 * 255, 0)


def cases(encre):
    """Les colonnes encrées qui se suivent."""
    r, debut = [], None
    for x, plein in enumerate([*(encre > 0).any(0), False]):
        if plein and debut is None:
            debut = x
        elif not plein and debut is not None:
            r.append((debut, x))
            debut = None
    return r


class Dessin:
    def __init__(self, police, gras):
        self.police, self.gras, self.lettres = police, gras, {}

    def groupes(self, mots, places):
        """Une case par lettre, ou par groupe de lettres qui se touchent : le partage dont les largeurs collent le mieux."""
        lettres = mots.replace(' ', '')

        def partages(i, k):
            if k == len(places):
                return [[]] if i == len(lettres) else []
            return [[lettres[i:i + n], *reste] for n in (1, 2, 3) if i + n <= len(lettres) for reste in partages(i + n, k + 1)]

        largeurs = np.array([b - a for a, b in places])

        def ecart(partage):
            t = np.array([sum(self.police.getlength(c) for c in groupe) for groupe in partage])
            return ((t @ largeurs / (t @ t) * t - largeurs) ** 2).sum()
        return min(partages(0, 0), key=ecart)

    def lettre(self, texte):
        if texte not in self.lettres:
            gx, gy = self.gras
            x0, y0, x1, y1 = self.police.getbbox(texte, anchor='ls')
            image = Image.new('L', (x1 - x0 + 2 * gx, y1 - y0 + 2 * gy))
            ImageDraw.Draw(image).text((gx - x0, gy - y0), texte, 255, font=self.police, anchor='ls')
            a = np.asarray(image)
            for axe, n in ((1, gx), (0, gy)):
                a = np.maximum.reduce([np.roll(a, d, axe) for d in range(-n, n + 1)])
            self.lettres[texte] = Image.fromarray(a), y0 - gy, y1 + gy
        return self.lettres[texte]

    def poser(self, toile, texte, gauche, droite, base, taille, k):
        image, haut, bas = self.lettre(texte)
        x0, x1 = round(gauche * k), max(round(gauche * k) + 1, round(droite * k))
        y0, y1 = round((base + haut * taille) * k), round((base + bas * taille) * k)
        a = np.asarray(image.resize((x1 - x0, max(1, y1 - y0)), Image.LANCZOS if k > 4 else Image.BOX), float)
        h, w = toile.shape
        a = a[max(0, -y0):h - y0, max(0, -x0):w - x0]
        zone = toile[max(0, y0):max(0, y0) + a.shape[0], max(0, x0):max(0, x0) + a.shape[1]]
        np.maximum(zone, a, out=zone)

    def titre(self, mots, encre):
        places = cases(encre)
        groupes = self.groupes(mots, places)
        h, w = encre.shape
        haut = -self.police.getbbox('L', anchor='ls')[1]
        lignes = np.where(encre[:, places[0][0]:places[0][1]].max(1) > 0)[0]
        hauteur = lignes[-1] - lignes[0]

        def erreur(texte, gauche, droite, base, taille):
            toile = np.zeros((h * 4, w * 4))
            self.poser(toile, texte, gauche, droite, base, taille, 4)
            a, b = int(max(0, gauche - 2)), int(min(w, droite + 2))
            return ((toile.reshape(h, 4, w, 4).mean((1, 3))[:, a:b] - encre[:, a:b]) ** 2).sum()

        # La ligne de base et la hauteur sur tout le titre, puis les bords de chaque case, au quart de pixel.
        _, base, taille = min((sum(erreur(t, *p, b, z / haut) for t, p in zip(groupes, places)), b, z / haut)
                              for b in np.arange(lignes[-1] - .5, lignes[-1] + 1.8, .25) for z in np.arange(hauteur - 1.5, hauteur + 2.1, .25))
        toile = np.zeros((h * ECHELLE, w * ECHELLE))
        for t, (a, b) in zip(groupes, places):
            _, gauche, droite = min((erreur(t, a + i, b + j, base, taille), a + i, b + j) for i, j in product(np.arange(-.5, 1.1, .25), np.arange(-1, .6, .25)))
            self.poser(toile, t, gauche, droite, base, taille, ECHELLE)
        ressemblance = np.corrcoef(toile.reshape(h, ECHELLE, w, ECHELLE).mean((1, 3)).ravel(), encre.ravel())[0, 1]
        return Image.fromarray(np.clip(toile, 0, 255).round().astype('u1')), ressemblance


def ecrire(nom, image):
    """L'image nette à bords transparents, puis les six étapes sur fond noir. Les floues suffisent en deux fois moins grand."""
    Image.merge('LA', (Image.new('L', image.size, 255), image)).save(SORTIE / f'{nom}.png', optimize=True)
    for i, (rayon, force) in enumerate(FLOU):
        etape = image
        if rayon:
            etape = image.resize((image.width // 2, image.height // 2), Image.BOX).filter(ImageFilter.GaussianBlur(rayon * ECHELLE / 2)).point(lambda v: min(255, round(v * force)))
        etape.save(SORTIE / f'{nom}-{i}.png', optimize=True)


def principal(archive, police=POLICE):
    police = ImageFont.truetype(police, 1000)
    SORTIE.mkdir(parents=True, exist_ok=True)
    for chapitre, nom in enumerate(NOMS, 1):
        for sorte, mots, fichier in (('name', nom, NOM), ('number', f'Chapitre {chapitre}', NUMERO)):
            image, ressemblance = Dessin(police, GRAS[sorte]).titre(mots, lire(archive, DOSSIERS + chapitre - 1, fichier))
            ecrire(f'{sorte}{chapitre}', image)
            print(f'{mots} : ressemblance {ressemblance:.3f}')


if __name__ == '__main__':
    principal(*sys.argv[1:])
