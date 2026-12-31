"""Enlève l'effet fantôme des cinématiques françaises, avant de les agrandir.

Elles ont été faites à 15 images par seconde, puis ramenées à 12,5 pour l'Europe en mélangeant les images voisines : sur cinq images du disque,
quatre en montrent deux à la fois. Le mélange est régulier, les images de départ se retrouvent donc : six pour cinq.

nettoyage.json donne pour chaque vidéo ce qui a été mesuré sur les quatre disques français. Aucune image n'y est, seulement des nombres :
  images     nombre d'images sur le disque
  loi        [a, b] : l'image n du disque est prise à l'instant n + (n (1 - b) - a) / 5 + 1, compté en images de départ
  plans      images du disque [début, fin[ traitées ensemble, sans celles qui mélangent deux plans
  coupes     première image de départ de chaque nouveau plan
  morceaux   première image de départ de chaque morceau à agrandir
  reprises   images de départ prises telles quelles sur le disque : {image de départ : image du disque}
  eclairs    images de départ claires entre deux images noires

Le travail se fait par blocs, gardés dans le dossier de la vidéo : après une pause, seul le bloc en cours est à refaire.
"""
import os
import threading
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import cv2
import numpy as np

BLOC, MARGE = 110, 10     # images du disque par bloc, et images de plus de chaque côté pour que les blocs se raccordent
AUTOUR, REFAITES = 8, 3   # images de départ regardées et refaites de chaque côté d'une coupe
FILS = min(os.cpu_count() or 1, 16)


# ---- Le mélange ----

def instants(t):
    """L'instant de chaque image du disque, en images de départ. Tout près d'un entier, elle n'est pas mélangée."""
    a, b = t['loi']
    n = np.arange(t['images'])
    x = n + (n * (1 - b) - a) / 5 + 1
    return np.where(np.abs(x - np.rint(x)) < .05, np.rint(x), x)


def bornes(x):
    """Première et dernière image de départ que ces images du disque contiennent."""
    return int(np.floor(x[0])), int(np.ceil(x[-1]))


def poids(x, debut, n):
    """Ce que chaque image de départ pèse dans chaque image du disque : à l'instant 3,2 il y a 80 % de la 3 et 20 % de la 4."""
    A = np.zeros((len(x), n), np.float32)
    for k, instant in enumerate(x):
        i = int(np.floor(instant))
        f = instant - i
        A[k, i - debut] += 1 - f
        if f > 1e-4:
            A[k, i + 1 - debut] += f
    return A


# ---- Le mouvement ----

LOCAL = threading.local()


def mouvement(a, b):
    """Le déplacement de chaque point entre a et b. Calculé deux fois plus grand, ces images sont petites."""
    if not hasattr(LOCAL, 'dis'):
        LOCAL.dis = cv2.DISOpticalFlow_create(cv2.DISOPTICAL_FLOW_PRESET_MEDIUM)
        LOCAL.dis.setFinestScale(0)
    a2, b2 = (cv2.resize(np.clip(x.mean(2), 0, 255).astype(np.uint8), None, fx=2, fy=2, interpolation=cv2.INTER_CUBIC) for x in (a, b))
    return cv2.resize(LOCAL.dis.calc(a2, b2, None), (a.shape[1], a.shape[0]), interpolation=cv2.INTER_AREA) / 2


def deplacer(image, f):
    h, w = f.shape[:2]
    x, y = np.meshgrid(np.arange(w, dtype=np.float32), np.arange(h, dtype=np.float32))
    return cv2.remap(image, x + f[..., 0], y + f[..., 1], cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)


def milieu(a, b):
    """L'image à mi-chemin entre a et b, et la confiance en chaque point : 1 quand les deux côtés sont d'accord."""
    u, v = deplacer(a, -.5 * mouvement(a, b)), deplacer(b, -.5 * mouvement(b, a))
    ecart = cv2.GaussianBlur(np.abs(u - v).mean(2), (0, 0), 2)
    return (u + v) / 2, np.exp(-(ecart / 12) ** 2)


# ---- Les images de départ ----

def separer(disque, A, tours=40, fidele=10., rho=.08):
    """Parmi les images qui redonnent le disque une fois mélangées, celles qui ont le moins de contours : un double en ajoute.
    Méthode des directions alternées (ADMM), résolue par fréquence."""
    n = A.shape[1]
    _, h, w, _ = disque.shape
    X = disque.transpose(0, 3, 1, 2)
    val, U = np.linalg.eigh((A.T @ A).astype(np.float64))
    U, val = U.astype(np.float32), np.maximum(val, 0).astype(np.float32)
    AtX = np.tensordot(A.T, X, 1)
    fy, fx = np.fft.fftfreq(h)[:, None], np.fft.rfftfreq(w)[None]
    laplacien = (np.abs(np.exp(2j * np.pi * fx) - 1) ** 2 + np.abs(np.exp(2j * np.pi * fy) - 1) ** 2).astype(np.float32)
    D = 1 / (fidele * val[:, None, None, None] + rho * laplacien[None, None] + 1e-4)
    # Au départ, chaque image est celle du disque où elle pèse le plus.
    s = X[A.argmax(0)].copy()
    gx, gy = np.roll(s, -1, 3) - s, np.roll(s, -1, 2) - s
    ux, uy = np.zeros_like(s), np.zeros_like(s)
    with ThreadPoolExecutor(FILS) as fils:
        for _ in range(tours):
            vx, vy = gx - ux, gy - uy
            q = fidele * AtX + rho * (np.roll(vx, 1, 3) - vx + np.roll(vy, 1, 2) - vy) + 1e-4 * s
            q = np.stack(list(fils.map(lambda y: np.fft.rfft2(y).astype(np.complex64), q)))
            q = np.tensordot(U, D * np.tensordot(U.T, q, 1), 1)
            s = np.stack(list(fils.map(lambda y: np.fft.irfft2(y, (h, w)).astype(np.float32), q)))
            tx, ty = np.roll(s, -1, 3) - s + ux, np.roll(s, -1, 2) - s + uy
            k = np.maximum(1 - 1 / (rho * np.sqrt((tx ** 2 + ty ** 2).sum(1, keepdims=True)) + 1e-6), 0)
            gx, gy = k * tx, k * ty
            ux, uy = tx - gx, ty - gy
    return np.clip(s.transpose(0, 2, 3, 1), 0, 255)


def raffiner(disque, A, s, coupes=None, tours=5, force=.12, retenue=.004):
    """Il manque une équation par cycle de cinq images : on la remplace par « chaque image est à mi-chemin de ses voisines ».
    coupes : rangs où un plan commence. Une image au bord d'un plan ne regarde alors que le sien, d'après le mouvement prolongé."""
    G, C, n = A.T @ A, np.tensordot(A.T, disque, 1), len(s)
    depart = s.copy()

    def attendue(i):
        """L'image que ses voisines annoncent, et la confiance."""
        avant, apres = i > 0 and i not in (coupes or ()), i + 1 < n and i + 1 not in (coupes or ())
        if avant and apres:
            return milieu(s[i - 1], s[i + 1])
        if coupes is None or not (avant or apres):
            return s[i], np.zeros(s.shape[1:3], np.float32)
        pas = -1 if avant else 1
        v, w = i + pas, i + 2 * pas
        meme_plan = 0 <= w < n and (v if avant else w) not in coupes
        # Avec plus de confiance, un ciel se met à tourbillonner.
        peu = np.full(s.shape[1:3], .1, np.float32)
        return (deplacer(s[v], cv2.GaussianBlur(mouvement(s[v], s[w]), (0, 0), 8)) if meme_plan else s[v]), peu

    with ThreadPoolExecutor(FILS) as fils:
        for _ in range(tours):
            m, confiance = map(np.stack, zip(*fils.map(attendue, range(n))))
            L = (force * confiance)[..., None].astype(np.float32)
            s = s.copy()
            for _ in range(4):
                for i in range(n):
                    voisines = sum(G[i, j] * s[j] for j in range(max(0, i - 2), min(n, i + 3)) if j != i and G[i, j])
                    s[i] = (C[i] + L[i] * m[i] + retenue * depart[i] - voisines) / (G[i, i] + L[i] + retenue)
            s = np.clip(s, 0, 255)
    return s


# ---- Une vidéo ----

class Nettoyage:
    """Les images de départ d'une vidéo, calculées par blocs au fur et à mesure des demandes."""

    def __init__(self, dossier, infos, t, avance=lambda: None):
        self.dossier, self.t, self.avance = Path(dossier), t, avance
        self.disque = np.memmap(self.dossier / 'images.rgba', np.uint8, 'r', shape=(infos['frames'], infos['height'], infos['width'], 4))
        self.x = instants(t)
        self.blocs = []           # (première, dernière image de départ, rang du premier et du dernier bloc du plan, début, fin, plan)
        for plan in t['plans']:
            a, b = plan
            fins = [c for c in range(a + BLOC, b, BLOC) if b - c >= 12] + [b]
            for debut, fin in zip([a] + fins, fins):
                premiere = bornes(self.x[debut:fin])[0]
                derniere = bornes(self.x[a:b])[1] if fin == b else bornes(self.x[fin:b])[0] - 1
                self.blocs.append((premiere, derniere, bornes(self.x[a:b]), debut, fin, (a, b)))

    def lire(self, a, b):
        return self.disque[a:b, :, :, :3].astype(np.float32)

    def garder(self, nom, calcul):
        """Un résultat déjà calculé est relu. Il n'a son nom qu'une fois complet."""
        f = self.dossier / f'{nom}.npy'
        try:
            r = np.load(f)
        except (OSError, ValueError, EOFError):
            # Les fils sont déjà les nôtres : ceux d'OpenCV en plus ne feraient que ralentir.
            fils = cv2.getNumThreads()
            cv2.setNumThreads(1)
            try:
                r = np.clip(np.rint(calcul()), 0, 255).astype(np.uint8)
            finally:
                cv2.setNumThreads(fils)
            partiel = self.dossier / f'{nom}.part.npy'
            np.save(partiel, r)
            os.replace(partiel, f)
        self.avance()
        return r

    def bloc(self, premiere, derniere, debut, fin, plan):
        a, b = max(plan[0], debut - MARGE), min(plan[1], fin + MARGE)
        x = self.x[a:b]
        i0, i1 = bornes(x)
        A, disque = poids(x, i0, i1 - i0 + 1), self.lire(a, b)
        return raffiner(disque, A, separer(disque, A))[premiere - i0:derniere + 1 - i0]

    def coupe(self, c):
        """Les images autour d'une coupe, refaites avec les deux plans ensemble. Rend la première et les images."""
        n = np.flatnonzero(np.abs(self.x - c + .5) <= AUTOUR * 1.2)
        a, b = n[0], n[-1] + 1
        i0, i1 = bornes(self.x[a:b])
        premiere, fin = max(i0, c - REFAITES), min(i1 + 1, c + REFAITES)

        def calcul():
            A, disque = poids(self.x[a:b], i0, i1 - i0 + 1), self.lire(a, b)
            return raffiner(disque, A, separer(disque, A), {z - i0 for z in self.t['coupes'] if i0 < z <= i1})[premiere - i0:fin - i0]
        return premiere, self.garder(f'coupe-{c}', calcul)

    def eclair(self, c):
        """Une image claire entre deux noires. Le mélange l'étale sur trois images du disque, et ce qui l'entoure s'en déduit exactement."""
        k = int(np.flatnonzero(np.floor(self.x) == c - 2)[-1])
        avant, pendant, apres = self.lire(k, k + 3)
        f = self.x[k:k + 3] - np.floor(self.x[k:k + 3])
        claire = np.clip(pendant / f[1], 0, 255)
        images = avant / (1 - f[0]), np.zeros_like(claire), claire, (apres - (1 - f[2]) * claire) / f[2]
        return {c - 2 + i: np.clip(np.rint(image), 0, 255).astype(np.uint8) for i, image in enumerate(images)}

    def etapes(self, debut, fin):
        """Ce qu'il faut calculer pour les images de départ [début, fin[ : les blocs, puis les coupes."""
        blocs = [b for b in self.blocs if b[0] < fin and b[1] >= debut]
        return blocs, [c for c in self.t['coupes'] if c - REFAITES < fin and c + REFAITES > debut]

    def images(self, debut, fin):
        """Les images de départ [début, fin[."""
        blocs, coupes = self.etapes(debut, fin)
        r, marges = {}, {}
        for premiere, derniere, (p0, p1), a, b, plan in blocs:
            bloc = self.garder(f'bloc-{a}', lambda: self.bloc(premiere, derniere, a, b, plan))
            for i, image in enumerate(bloc, premiere):
                # Deux plans se partagent parfois une image : elle vient de celui où elle est le plus loin du bord.
                marge = min(i - p0, p1 - i)
                if i not in r or marge > marges[i]:
                    r[i], marges[i] = image, marge
        for c in coupes:
            premiere, images = self.coupe(c)
            r.update(enumerate(images, premiere))
        for c in self.t.get('eclairs', ()):
            r.update(self.eclair(c))
        for i, n in self.t.get('reprises', {}).items():
            r[int(i)] = self.disque[n, :, :, :3]
        # Le disque s'arrête parfois juste avant la dernière.
        for i in range(debut, fin):
            if i not in r:
                r[i] = r[i - 1]
        return np.stack([r[i] for i in range(debut, fin)])
