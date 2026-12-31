"""Fabrique le pack des cinématiques HD déjà faites : une vidéo verrouillée par fichier, et pack.json. Ne publie rien.

    python3 tools/french/pack_videos.py <dossier des mp4> <dossier STR des disques> <dossier de sortie neuf> --base-url https://... [--publie]

Chaque vidéo est chiffrée avec une clé tirée du fichier NOM.IKI des disques : voir « Pack de cinématiques » dans launcher/CONTRAT.md.
Les mêmes entrées donnent toujours les mêmes fichiers. Copie ensuite pack.json dans launcher/cinematiques. Demande openssl.
"""
import argparse
import hashlib
import hmac
import json
import re
import struct
import subprocess
import sys
import time
import urllib.parse
from pathlib import Path

from construire import MOTS_PRIVES, Refus, exiger

LISTE = Path(__file__).resolve().parents[2] / 'launcher' / 'cinematiques' / 'liste.json'
BLOC = 1 << 20
# Un secteur entier de CD : le jeu garde les .IKI ainsi, avec leur son.
SECTEUR = 2352

CONTENEURS = (b'moov', b'trak', b'mdia', b'minf', b'stbl', b'edts', b'dinf', b'udta', b'ilst')
# Des nombres, sans texte.
TABLES = (b'mvhd', b'tkhd', b'mdhd', b'elst', b'vmhd', b'stts', b'stss', b'ctts', b'stsc', b'stsz', b'stco', b'co64', b'sdtp', b'sgpd', b'sbgp', b'avcC', b'btrt', b'colr', b'pasp')
# Les seuls textes qu'une vidéo peut porter : ceux que ffmpeg écrit. Un nom de personne ne se reconnaît pas, on n'accepte donc que le connu.
TEXTES = re.compile(rb'|VideoHandler|mdirappl|Lavf[\d.]+|(Lavc[\d.]+ )?libx264')


def empreinte(chemin, somme=None):
    somme = somme or hashlib.sha256()
    with open(chemin, 'rb') as f:
        while bloc := f.read(BLOC):
            somme.update(bloc)
    return somme


# ---- Contrôle des vidéos ----

def boites(octets):
    """Les boîtes d'un morceau de MP4, l'une après l'autre."""
    place = 0
    while place < len(octets):
        exiger(place + 8 <= len(octets), 'fichier abîmé')
        taille, genre = struct.unpack_from('>I4s', octets, place)
        exiger(8 <= taille <= len(octets) - place, 'fichier abîmé')
        yield genre, octets[place + 8:place + taille]
        place += taille


def feuilles(octets):
    """Les boîtes qui n'en contiennent pas d'autres, à tous les étages."""
    for genre, contenu in boites(octets):
        if genre in CONTENEURS:
            yield from feuilles(contenu)
        elif genre == b'meta':
            yield from feuilles(contenu[4:])
        else:
            yield genre, contenu


def texte_permis(octets, ou):
    texte = octets.strip(b'\0')
    exiger(TEXTES.fullmatch(texte), f'texte inconnu dans {ou} : {texte[:60].decode("latin-1")!r}')


def controler_sommaire(moov, images):
    pistes = nombre = 0
    for genre, contenu in feuilles(moov):
        nom = genre.decode('latin-1')
        if genre == b'hdlr':
            if contenu[8:12] != b'mdir':
                pistes += 1
                exiger(contenu[8:12] == b'vide', 'il faut une seule piste, celle des images')
            texte_permis(contenu[8 if contenu[8:12] == b'mdir' else 24:], nom)
        elif genre == b'stsd':
            entrees = list(boites(contenu[8:]))
            exiger([g for g, _ in entrees] == [b'avc1'], 'la vidéo n\'est pas en H.264')
            texte_permis(entrees[0][1][43:74], nom)
            for g, _ in boites(entrees[0][1][78:]):
                exiger(g in TABLES, f'boîte inconnue : {g.decode("latin-1")}')
        elif genre == b'\xa9too':
            texte_permis(contenu[16:], nom)
        elif genre == b'dref':
            # Autre chose voudrait dire que les images sont dans un fichier à part, avec son chemin.
            exiger(contenu == b'\0\0\0\0\0\0\0\1\0\0\0\x0curl \0\0\0\1', 'dref : les images ne sont pas dans ce fichier')
        else:
            exiger(genre in TABLES, f'boîte inconnue : {nom}')
        if genre == b'stsz':
            nombre = struct.unpack_from('>I', contenu, 8)[0]
    exiger(pistes == 1, 'il faut une seule piste, celle des images')
    exiger(nombre == images, f'{nombre} images au lieu de {images}')


def controler(chemin, images):
    """Refuse une vidéo incomplète, sonore, ou qui dit quelque chose de celui qui l'a faite. Rend sa taille et son empreinte."""
    taille = chemin.stat().st_size
    vues = []
    with open(chemin, 'rb') as f:
        while f.tell() < taille:
            debut = f.tell()
            tete = f.read(16)
            exiger(len(tete) >= 8, 'fichier abîmé')
            longueur, genre = struct.unpack_from('>I4s', tete)
            saut = 8
            if longueur == 1 and len(tete) == 16:
                longueur, saut = struct.unpack_from('>Q', tete, 8)[0], 16
            exiger(saut <= longueur <= taille - debut, 'fichier abîmé')
            vues.append(genre)
            if genre != b'mdat':
                f.seek(debut + saut)
                contenu = f.read(longueur - saut)
                if genre == b'ftyp':
                    exiger(re.fullmatch(rb'isom.{4}(isom|iso\d|avc1|mp4\d)+', contenu, re.S), 'ftyp : format inconnu')
                elif genre == b'moov':
                    controler_sommaire(contenu, images)
                else:
                    exiger(genre == b'free' and not contenu.strip(b'\0'), f'boîte inconnue ou remplie : {genre.decode("latin-1")}')
            f.seek(debut + longueur)
    exiger(sorted(v for v in vues if v != b'free') == [b'ftyp', b'mdat', b'moov'], 'fichier abîmé')

    # x264 note ses réglages au début des images, et un film peut être fait de plusieurs morceaux : tout est lu.
    # Un mot de moins de 6 lettres se trouverait par hasard dans des centaines de Mo.
    interdits = [b'/home/', b'/users/', b':\\users\\', *(m.encode() for m in MOTS_PRIVES if len(m) >= 6)]
    recouvrement = max(map(len, interdits)) - 1
    somme, reste = hashlib.sha256(), b''
    with open(chemin, 'rb') as f:
        while bloc := f.read(BLOC):
            somme.update(bloc)
            lu = (reste + bloc).lower()
            exiger(not any(mot in lu for mot in interdits), 'un nom ou un chemin personnel est écrit dans le fichier')
            reste = lu[-recouvrement:]
    return taille, somme.hexdigest()


# ---- Verrou ----

def cle_video(nom, iki):
    return empreinte(iki, hmac.new(f'LOD-FR videos 1|{nom}'.encode(), digestmod=hashlib.sha256)).digest()


def verrouiller(nom, video, iki, cible, sha256_video):
    """16 octets de départ, tirés de la clé et de la vidéo pour que le pack se refasse à l'identique, puis AES-256-CBC."""
    cle = cle_video(nom, iki)
    depart = hmac.new(cle, f'iv|{sha256_video}'.encode(), hashlib.sha256).digest()[:16]
    with open(cible, 'wb') as sortie:
        sortie.write(depart)
        sortie.flush()
        r = subprocess.run(['openssl', 'enc', '-aes-256-cbc', '-K', cle.hex(), '-iv', depart.hex(), '-in', video], stdin=subprocess.DEVNULL, stdout=sortie, stderr=subprocess.DEVNULL)
    # Sans check=True : son message montrerait la clé.
    exiger(r.returncode == 0, f'openssl n\'a pas pu verrouiller {nom}')


# ---- Pack ----

def adresse(base):
    base = base.rstrip('/')
    try:
        u = urllib.parse.urlsplit(base)
        bonne = (u.scheme == 'https' or (u.scheme == 'http' and u.hostname == '127.0.0.1')) and u.hostname and not (u.username or u.query or u.fragment)
    except ValueError:
        bonne = False
    exiger(bonne and re.fullmatch(r'[!-~]+', base) and not set('?#"<>\\') & set(base), f'adresse refusée, il faut https:// sans compte ni paramètre : {base}')
    return base


def fabriquer(videos, disques, sortie, base, publie, liste):
    base = adresse(base)
    exiger(not sortie.exists() or not any(sortie.iterdir()), f'Le dossier de sortie n\'est pas vide : {sortie}')
    # Tout est contrôlé avant d'écrire quoi que ce soit.
    lues = {}
    for v in liste:
        video, iki = videos / f'{v["nom"]}.mp4', disques / f'{v["nom"]}.IKI'
        for f in (video, iki):
            exiger(f.is_file(), f'Il manque {f.name}')
        # La clé vient de ce fichier : vide ou coupé, la vidéo ne serait pas verrouillée, ou ne s'ouvrirait chez personne.
        exiger(iki.stat().st_size and iki.stat().st_size % SECTEUR == 0, f'{iki.name} n\'est pas fait de secteurs entiers')
        try:
            lues[v['nom']] = controler(video, v['rendues'])
        except (Refus, struct.error) as e:
            raise Refus(f'{video.name} : {e}') from None

    sortie.mkdir(parents=True, exist_ok=True)
    fichiers = []
    for v in liste:
        nom = v['nom']
        taille, somme = lues[nom]
        cible = sortie / f'{nom}.lodv'
        verrouiller(nom, videos / f'{nom}.mp4', disques / f'{nom}.IKI', cible, somme)
        octets = cible.stat().st_size
        exiger(octets == 16 + (taille // 16 + 1) * 16, f'{cible.name} n\'a pas la taille attendue')
        fichiers.append({'nom': nom, 'url': f'{base}/{cible.name}', 'octets': octets, 'sha256': empreinte(cible).hexdigest(), 'octetsVideo': taille, 'sha256Video': somme, 'images': v['rendues']})
        print(f'{nom:9} {v["rendues"]:5} images {octets:12} octets', flush=True)
    # Une vidéo par ligne : un changement se relit dans l'historique.
    tete = json.dumps({'schema': 1, 'version': '1', 'publie': publie, 'page': base}, ensure_ascii=False)
    lignes = ',\n'.join(' ' + json.dumps(f, ensure_ascii=False) for f in fichiers)
    (sortie / 'pack.json').write_text(f'{tete[:-1]}, "fichiers": [\n{lignes}\n]}}\n', encoding='utf-8', newline='\n')
    print(f'{len(fichiers)} vidéos, {sum(f["octets"] for f in fichiers)} octets')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('videos', type=Path)
    parser.add_argument('disques', type=Path)
    parser.add_argument('sortie', type=Path)
    parser.add_argument('--base-url', required=True, help='où seront les fichiers .lodv')
    parser.add_argument('--publie', action='store_true', help='le launcher propose le téléchargement')
    a = parser.parse_args()
    debut = time.monotonic()
    try:
        fabriquer(a.videos, a.disques, a.sortie, a.base_url, a.publie, json.loads(LISTE.read_text(encoding='utf-8')))
    except Refus as e:
        sys.exit(f'Refusé. {e}')
    print(f'{time.monotonic() - debut:.0f} secondes')
