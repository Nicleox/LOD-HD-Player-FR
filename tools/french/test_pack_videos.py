"""Tests de pack_videos.py avec de petites vidéos inventées : python3 -m unittest discover -s tools/french"""
import base64
import contextlib
import hashlib
import hmac
import io
import json
import shutil
import struct
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import pack_videos

RACINE = Path(__file__).resolve().parents[2]
BASE = 'https://exemple.test/pack'
LISTE = [{'nom': 'UNH', 'images': 60, 'rendues': 72}, {'nom': 'DEUXH', 'images': 50, 'rendues': 50}]
# Le même exemple est dans launcher/tests/Cinematiques.Tests.ps1 : les deux langages doivent garder la même recette.
EXEMPLE = 'Xm8mtN1+qe5oDhd1sr/677PrI7W3t/MwU7SaU5HU0Nk='


def boite(genre, *corps):
    corps = b''.join(corps)
    return struct.pack('>I', 8 + len(corps)) + genre + corps


def piste(images, genre=b'vide', codec=b'avc1', nom=b'VideoHandler', codeur=b'Lavc63.1.102 libx264', plus=b''):
    entree = boite(codec, bytes(6), b'\0\1', bytes(24), bytes(10), bytes([len(codeur)]), codeur.ljust(31, b'\0'), b'\0\x18\xff\xff', boite(b'avcC', b'\1d'))
    table = boite(b'stbl', boite(b'stsd', bytes(4), struct.pack('>I', 1), entree), boite(b'stsz', bytes(8), struct.pack('>I', images)), plus)
    return boite(b'trak', boite(b'tkhd', bytes(84)), boite(b'mdia', boite(b'hdlr', bytes(8), genre, bytes(12), nom, b'\0'),
                                                           boite(b'minf', boite(b'dinf', boite(b'dref', bytes(4), b'\0\0\0\1', boite(b'url ', b'\0\0\0\1'))), table)))


def mp4(images, pistes=None, outil=b'Lavf63.1.102', nom_outil=b'\xa9too', apres=b'', donnees=bytes([7]) * 900):
    udta = boite(b'udta', boite(b'meta', bytes(4), boite(b'hdlr', bytes(8), b'mdirappl', bytes(9)), boite(b'ilst', boite(nom_outil, boite(b'data', b'\0\0\0\1', bytes(4), outil)))))
    moov = boite(b'moov', boite(b'mvhd', bytes(100)), *(pistes or [piste(images)]), udta)
    return boite(b'ftyp', b'isom\0\0\2\0isomiso2avc1mp41') + moov + boite(b'free') + boite(b'mdat', donnees) + apres


class Pack(unittest.TestCase):
    def setUp(self):
        dossier = tempfile.TemporaryDirectory()
        self.addCleanup(dossier.cleanup)
        self.base = Path(dossier.name) / "l'essai é"
        self.videos, self.disques, self.sortie = (self.base / n for n in ('videos', 'STR', 'sortie'))
        self.videos.mkdir(parents=True)
        self.disques.mkdir()
        for v in LISTE:
            self.ecrire(v['nom'], mp4(v['rendues']))
            (self.disques / f"{v['nom']}.IKI").write_bytes(v['nom'].encode() * 705600)
        mots = mock.patch.object(pack_videos, 'MOTS_PRIVES', ('jeanmachin', 'pc-j'))
        mots.start()
        self.addCleanup(mots.stop)

    def ecrire(self, nom, octets):
        (self.videos / f'{nom}.mp4').write_bytes(octets)

    def fabriquer(self, sortie=None, base=BASE, publie=False):
        sortie = sortie or self.sortie
        with contextlib.redirect_stdout(io.StringIO()):
            pack_videos.fabriquer(self.videos, self.disques, sortie, base, publie, LISTE)
        return json.loads((sortie / 'pack.json').read_text(encoding='utf-8'))

    def refuse(self, morceau, **options):
        with self.assertRaises(pack_videos.Refus) as contexte:
            self.fabriquer(**options)
        self.assertIn(morceau, str(contexte.exception))
        self.assertFalse(self.sortie.exists(), 'rien ne doit être écrit après un refus')


class Verrou(Pack):
    def test_recette_du_verrou(self):
        """Refait ici à la main, sans les fonctions de l'outil."""
        self.fabriquer()
        clair = (self.videos / 'UNH.mp4').read_bytes()
        cle = hmac.new(b'LOD-FR videos 1|UNH', b'UNH' * 705600, hashlib.sha256).digest()
        iv = hmac.new(cle, b'iv|' + hashlib.sha256(clair).hexdigest().encode(), hashlib.sha256).digest()[:16]
        verrouille = (self.sortie / 'UNH.lodv').read_bytes()
        self.assertEqual(iv, verrouille[:16])
        ouvert = subprocess.run(['openssl', 'enc', '-d', '-aes-256-cbc', '-K', cle.hex(), '-iv', iv.hex()], input=verrouille[16:], capture_output=True, check=True)
        self.assertEqual(clair, ouvert.stdout)

    def test_exemple_partage_avec_le_launcher(self):
        (self.disques / 'UNH.IKI').write_bytes(b'UNH')
        self.ecrire('UNH', b'bonjour')
        cible = self.base / 'UNH.lodv'
        pack_videos.verrouiller('UNH', self.videos / 'UNH.mp4', self.disques / 'UNH.IKI', cible, hashlib.sha256(b'bonjour').hexdigest())
        self.assertEqual(EXEMPLE, base64.b64encode(cible.read_bytes()).decode())

    def test_deux_fabrications_identiques(self):
        autre = self.base / 'autre'
        self.fabriquer()
        self.fabriquer(autre)
        self.assertEqual(['DEUXH.lodv', 'UNH.lodv', 'pack.json'], sorted(f.name for f in autre.iterdir()))
        for f in autre.iterdir():
            self.assertEqual(f.read_bytes(), (self.sortie / f.name).read_bytes(), f.name)

    @unittest.skipUnless(shutil.which('pwsh'), 'pwsh manque')
    def test_le_launcher_ouvre_ce_que_python_verrouille(self):
        self.fabriquer()
        script = self.base / 'ouvrir.ps1'
        script.write_text('''param($Noyau, $Disques, $Pack, $Sortie)
$ErrorActionPreference = 'Stop'
. "$Noyau/Commun.ps1"; . "$Noyau/Cinematiques.ps1"
foreach ($nom in 'UNH', 'DEUXH') { Expand-Video "$Pack/$nom.lodv" (Get-CleVideo $nom "$Disques/$nom.IKI") "$Sortie/$nom.ouvert" }
''', encoding='utf-8-sig')
        r = subprocess.run(['pwsh', '-NoProfile', '-File', script, RACINE / 'launcher/noyau', self.disques, self.sortie, self.base], capture_output=True, text=True, stdin=subprocess.DEVNULL)
        self.assertEqual(0, r.returncode, r.stderr)
        clairs = [(self.videos / f'{n}.mp4').read_bytes() for n in ('UNH', 'DEUXH')]
        self.assertEqual([hashlib.sha256(c).hexdigest() for c in clairs], r.stdout.split())
        self.assertEqual(clairs, [(self.base / f'{n}.ouvert').read_bytes() for n in ('UNH', 'DEUXH')])


class Catalogue(Pack):
    def test_catalogue_exact(self):
        c = self.fabriquer(base=BASE + '/')
        fichiers = c.pop('fichiers')
        self.assertEqual({'schema': 1, 'version': '1', 'publie': False, 'page': BASE}, c)
        self.assertEqual(['UNH', 'DEUXH'], [f['nom'] for f in fichiers])
        clair, verrouille = (self.videos / 'UNH.mp4').read_bytes(), (self.sortie / 'UNH.lodv').read_bytes()
        self.assertEqual({'nom': 'UNH', 'url': BASE + '/UNH.lodv', 'octets': len(verrouille), 'sha256': hashlib.sha256(verrouille).hexdigest(),
                          'octetsVideo': len(clair), 'sha256Video': hashlib.sha256(clair).hexdigest(), 'images': 72}, fichiers[0])
        brut = (self.sortie / 'pack.json').read_bytes()
        self.assertTrue(brut.startswith(b'{') and brut.endswith(b'}\n') and b'\r' not in brut)

    def test_publie_seulement_si_demande(self):
        self.assertIs(True, self.fabriquer(publie=True)['publie'])

    def test_adresse(self):
        for base in ('http://exemple.test/x', 'ftp://exemple.test', 'https://', 'exemple.test', 'https://moi:secret@exemple.test/x', 'https://exemple.test/x?a=1', 'https://exemple.test/x#a', 'http://127.0.0.1.exemple.test/', 'https://exemple.test/a b'):
            with self.subTest(base):
                self.refuse('adresse', base=base)
        self.assertEqual('http://127.0.0.1:8080/UNH.lodv', self.fabriquer(base='http://127.0.0.1:8080')['fichiers'][0]['url'])

    def test_sortie_deja_remplie(self):
        self.fabriquer()
        with self.assertRaises(pack_videos.Refus):
            self.fabriquer()


class Controles(Pack):
    def cas(self, morceau, octets, nom='UNH'):
        self.ecrire(nom, octets)
        self.refuse(morceau)

    def test_fichier_manquant(self):
        (self.videos / 'DEUXH.mp4').unlink()
        self.refuse('DEUXH.mp4')

    def test_disque_manquant(self):
        (self.disques / 'DEUXH.IKI').unlink()
        self.refuse('DEUXH.IKI')

    def test_disque_vide_ou_coupe(self):
        for octets in (b'', bytes(2352 * 3 - 1)):
            with self.subTest(len(octets)):
                (self.disques / 'DEUXH.IKI').write_bytes(octets)
                self.refuse('DEUXH.IKI')

    def test_la_cle_ne_sort_pas_dans_une_erreur(self):
        with mock.patch.object(pack_videos.subprocess, 'run', return_value=mock.Mock(returncode=1)), self.assertRaises(pack_videos.Refus) as contexte:
            self.fabriquer()
        self.assertNotRegex(str(contexte.exception), '[0-9a-f]{16}')

    def test_nombre_d_images(self):
        self.cas('71 images au lieu de 72', mp4(71))

    def test_piste_son(self):
        self.cas('une seule piste', mp4(72, [piste(72), piste(9, genre=b'soun', codec=b'mp4a')]))
        self.cas('une seule piste', mp4(72, [piste(72, genre=b'soun')]))
        self.cas('une seule piste', mp4(72, [piste(72), piste(72)]))

    def test_autre_codec(self):
        self.cas('H.264', mp4(72, [piste(72, codec=b'hvc1')]))

    def test_fichier_coupe(self):
        self.cas('abîmé', mp4(72)[:-10])
        self.cas('abîmé', b'')
        self.cas('abîmé', b'pas du tout une video')

    def test_metadonnees_inconnues(self):
        """Une liste de ce qui est permis : un nom de personne ne se reconnaît pas."""
        self.cas('Jeanne', mp4(72, outil=b'Jeanne'))
        self.cas('Jeanne', mp4(72, [piste(72, nom=b'Jeanne')]))
        self.cas('Jeanne', mp4(72, [piste(72, codeur=b'Jeanne')]))
        self.cas('nam', mp4(72, nom_outil=b'\xa9nam'))
        self.cas('uuid', mp4(72, apres=boite(b'uuid', bytes(16), b'Jeanne')))
        self.cas('free', mp4(72, apres=boite(b'free', b'Jeanne')))
        self.cas('ftyp', mp4(72).replace(b'iso2', b'Jean'))
        self.cas('xxxx', mp4(72, [piste(72, plus=boite(b'xxxx', b'Jeanne'))]))
        self.cas('dref', mp4(72).replace(b'url \0\0\0\1', b'url \0\0\0\0'))

    def test_chemin_ou_nom_dans_les_images(self):
        """x264 note ses réglages au début des images."""
        # À cheval sur deux blocs de lecture.
        avant = pack_videos.BLOC - len(mp4(72, donnees=b'')) - 5
        for texte in (b'/home/quelquun/x', b'C:\\Users\\quelquun', b'fait par JeanMachin'):
            with self.subTest(texte):
                self.cas('nom ou un chemin', mp4(72, donnees=bytes(avant) + texte + bytes(4000)))
        # Trop court pour être cherché dans des centaines de Mo d'images sans fausse alerte.
        self.ecrire('UNH', mp4(72, donnees=b'pc-j' * 40))
        self.fabriquer()


class Livre(unittest.TestCase):
    def test_le_catalogue_livre_suit_la_liste(self):
        dossier = RACINE / 'launcher/cinematiques'
        liste = json.loads((dossier / 'liste.json').read_text(encoding='utf-8'))
        pack = json.loads((dossier / 'pack.json').read_text(encoding='utf-8'))
        self.assertEqual([(v['nom'], v['rendues']) for v in liste], [(f['nom'], f['images']) for f in pack['fichiers']])
        self.assertEqual(18, len({f['sha256'] for f in pack['fichiers']}))


if __name__ == '__main__':
    unittest.main()
