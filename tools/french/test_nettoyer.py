"""Tests de launcher/cinematiques/nettoyer.py et de ses mesures. python -m unittest discover -s tools/french

Les images sont inventées : une vidéo nette à 15 images par seconde est mélangée comme sur les disques, puis on vérifie qu'on la retrouve.
Il faut numpy et opencv-python, que le launcher installe avec ses outils. Sans eux, seules les mesures sont contrôlées."""
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

CINEMATIQUES = Path(__file__).resolve().parents[2] / 'launcher' / 'cinematiques'
sys.path.insert(0, str(CINEMATIQUES))
import ameliorer  # noqa: E402
from test_ameliorer import FAUX_SEEDVR2  # noqa: E402

try:
    import cv2
    import numpy as np
    import nettoyer
except ImportError:
    cv2 = None


def groupes(images):
    """Comme Get-Groupes dans noyau/Cinematiques.ps1."""
    def simple(n):
        return 1 + max(0, -(-(n - 45) // 41))
    if images <= 250:
        return simple(images)
    return sum(simple(min(164, images - i) + (4 if i else 0)) for i in range(0, images, 164))


class Mesures(unittest.TestCase):
    def setUp(self):
        self.table = json.loads((CINEMATIQUES / 'nettoyage.json').read_text(encoding='utf-8'))
        self.liste = {v['nom']: v for v in json.loads((CINEMATIQUES / 'liste.json').read_text(encoding='utf-8'))}

    def test_toutes_les_videos_melangees_y_sont(self):
        # DEMO2 est restée à 15 images par seconde sur les disques français.
        self.assertEqual(set(self.liste) - set(self.table), {'DEMO2'})
        self.assertEqual((self.liste['DEMO2']['images'], self.liste['DEMO2']['rendues']), (303, 303))

    def test_la_liste_prevoit_ce_qui_sera_rendu(self):
        for nom, t in self.table.items():
            v = self.liste[nom]
            self.assertEqual((v['images'], v['rendues']), (t['images'], ameliorer.rendues(t)), nom)
            self.assertEqual(v['groupes'], sum(groupes(b - a) for a, b in ameliorer.morceaux(t)), nom)

    def test_les_plans_et_les_coupes_se_suivent(self):
        for nom, t in self.table.items():
            fin = 0
            for a, b in t['plans']:
                self.assertTrue(fin <= a <= fin + 2 and b - a >= 4, f'{nom} {a}-{b}')
                fin = b
            self.assertEqual(fin, t['images'], nom)
            self.assertEqual(t['coupes'], sorted(set(t['coupes'])), nom)
            self.assertEqual(t['morceaux'][0], 0, nom)
            self.assertLessEqual(set(t['morceaux'][1:]), set(t['coupes']), nom)
            for a, b in ameliorer.morceaux(t):
                self.assertGreaterEqual(b - a, 8, f'{nom} {a}-{b}')

    def test_d_autres_disques_gardent_la_methode_simple(self):
        self.assertIsNotNone(ameliorer.mesures('DEMOH', 1152))
        self.assertIsNone(ameliorer.mesures('DEMOH', 1153))
        self.assertIsNone(ameliorer.mesures('DEMO2', 303))


H, L, COUPE = 64, 96, 61


def nettes(n=121):
    """Deux plans : un fond et un disque clair qui glissent, puis un autre fond dans l'autre sens."""
    alea = np.random.default_rng(3)
    fonds = [cv2.GaussianBlur(alea.uniform(0, 255, (H, L * 4, 3)).astype(np.float32), (0, 0), 3) * 1.6 - 60 for _ in range(2)]
    images = []
    for i in range(n):
        plan = int(i >= COUPE)
        x = 60 + (2 if plan else -1) * i + 100 * (1 - plan)
        image = np.clip(fonds[plan][:, x % (L * 3):x % (L * 3) + L], 20, 200).copy()
        cv2.circle(image, ((12 + 3 * (i % 28)), 30 + plan * 8), 7, (250, 240, 60 + 120 * plan), -1)
        images.append(image)
    return np.stack(images)


def ecart(a, b):
    """Rapport signal sur bruit, en décibels."""
    return 10 * np.log10(255 ** 2 / max(1e-3, np.mean((a.astype(np.float32) - b.astype(np.float32)) ** 2)))


@unittest.skipUnless(cv2, 'numpy ou opencv-python manque')
class Nettoyage(unittest.TestCase):
    def setUp(self):
        temporaire = tempfile.TemporaryDirectory()
        self.addCleanup(temporaire.cleanup)
        self.dossier = Path(temporaire.name) / 'MINIH'
        self.dossier.mkdir()
        self.nettes = nettes()
        # 101 images du disque pour 121 de départ, la première à l'instant 0,5 comme sur les vrais.
        self.table = {'images': 100, 'loi': [2.5, 0], 'plans': [[0, 50], [51, 100]], 'coupes': [COUPE], 'morceaux': [0, COUPE]}
        x = nettoyer.instants(self.table)
        self.disque = np.clip(np.rint(np.tensordot(nettoyer.poids(x, 0, 121), self.nettes, 1)), 0, 255).astype(np.uint8)
        self.infos = {'width': L, 'height': H, 'frames': 100, 'rate': '25/2'}
        np.concatenate([self.disque, np.full((100, H, L, 1), 255, np.uint8)], 3).tofile(self.dossier / 'images.rgba')
        (self.dossier / 'images.rgba.json').write_text(json.dumps(self.infos))

    def images(self, debut, fin):
        self.etapes = []
        return nettoyer.Nettoyage(self.dossier, self.infos, self.table, lambda: self.etapes.append(1)).images(debut, fin)

    def test_la_loi_du_melange(self):
        x = nettoyer.instants(self.table)
        np.testing.assert_allclose(x[:6], [.5, 1.7, 2.9, 4.1, 5.3, 6.5], atol=1e-6)
        A = nettoyer.poids(x[:3], 0, 4)
        np.testing.assert_allclose(A, [[.5, .5, 0, 0], [0, .3, .7, 0], [0, 0, .1, .9]], atol=1e-6)

    def test_les_doubles_disparaissent(self):
        r = self.images(0, 120)
        self.assertEqual((r.shape, r.dtype), ((120, H, L, 3), np.uint8))
        x = nettoyer.instants(self.table)
        proche = self.disque[[int(np.abs(x - i).argmin()) for i in range(120)]]
        dedans = [i for i in range(2, 118) if abs(i - COUPE + .5) > 4]
        avant, apres = (np.array([ecart(s[i], self.nettes[i]) for i in dedans]) for s in (proche, r))
        self.assertGreater(np.median(apres), np.median(avant) + 6)
        self.assertGreater(apres.min(), avant.min() + 3)

    def test_aucun_reste_de_l_autre_plan_a_la_coupe(self):
        r = self.images(0, 120)
        for i in range(COUPE - 3, COUPE + 3):
            self.assertGreater(ecart(r[i], self.nettes[i]), 24, f'image {i}')

    def test_morceau_par_morceau_donne_la_meme_chose(self):
        entier = self.images(0, 120)
        for f in self.dossier.glob('*.npy'):
            f.unlink()
        np.testing.assert_array_equal(np.concatenate([self.images(0, COUPE), self.images(COUPE, 120)]), entier)

    def test_ce_qui_est_fait_est_repris_sauf_s_il_est_abime(self):
        entier = self.images(0, COUPE)
        etapes = len(self.etapes)
        faits = {f: f.stat().st_mtime_ns for f in self.dossier.glob('*.npy')}
        self.assertEqual(len(faits), etapes)
        self.images(0, COUPE)
        self.assertEqual({f: f.stat().st_mtime_ns for f in self.dossier.glob('*.npy')}, faits)
        for abime in b'', next(iter(faits)).read_bytes()[:900]:
            next(iter(faits)).write_bytes(abime)
            np.testing.assert_array_equal(self.images(0, COUPE), entier)

    def test_un_eclair_d_une_image_ne_s_etale_pas(self):
        self.nettes[79:83] = self.nettes[79], np.zeros((H, L, 3)), np.full((H, L, 3), 230), np.zeros((H, L, 3))
        x = nettoyer.instants(self.table)
        self.assertIn(79, np.floor(x))
        disque = np.clip(np.rint(np.tensordot(nettoyer.poids(x, 0, 121), self.nettes, 1)), 0, 255).astype(np.uint8)
        np.concatenate([disque, np.full((100, H, L, 1), 255, np.uint8)], 3).tofile(self.dossier / 'images.rgba')
        self.table['eclairs'] = [81]
        r = self.images(COUPE, 120)
        for i in range(79, 83):
            self.assertGreater(ecart(r[i - COUPE], self.nettes[i]), 28, f'image {i}')

    def test_une_image_du_disque_reprise_telle_quelle(self):
        self.table['reprises'] = {'70': 58}
        np.testing.assert_array_equal(self.images(COUPE, 120)[70 - COUPE], self.disque[58])

    @unittest.skipUnless(shutil.which('ffmpeg'), 'ffmpeg manque')
    def test_du_disque_a_la_video_agrandie(self):
        racine = self.dossier.parent
        scripts, outils = racine / 'scripts', racine / 'outils'
        shutil.copytree(CINEMATIQUES, scripts, ignore=shutil.ignore_patterns('__pycache__'))
        (scripts / 'nettoyage.json').write_text(json.dumps({'MINIH': self.table}))
        binaires = outils / 'paquets' / 'imageio_ffmpeg' / 'binaries'
        binaires.mkdir(parents=True)
        (binaires / 'ffmpeg-essai-v1').symlink_to(shutil.which('ffmpeg'))
        (outils / 'seedvr2').mkdir()
        (outils / 'seedvr2' / 'inference_cli.py').write_text(FAUX_SEEDVR2, encoding='utf-8')
        (outils / 'seedvr2' / 'mode.txt').write_text('')
        # Un plan fait par une version d'avant, avec les doubles
        (self.dossier / '000.mkv').write_bytes(b'ancien')

        def lancer(*arguments):
            r = subprocess.run([sys.executable, '-I', '-X', 'utf8', scripts / 'ameliorer.py', *map(str, arguments), '--outils', outils, '--parent', str(os.getpid())], stdin=subprocess.DEVNULL, capture_output=True, timeout=300)
            self.assertEqual(r.returncode, 0, r.stderr.decode('utf-8', 'replace'))
        lancer('plans', self.dossier)
        self.assertFalse((self.dossier / '000.mkv').exists())
        video = json.loads((self.dossier / 'video.json').read_text())
        self.assertEqual(video, {'largeur': L, 'hauteur': H, 'cadence': '15/1', 'disque': 100, 'images': 120, 'plans': [{'debut': 0, 'fin': COUPE}, {'debut': COUPE, 'fin': 120}]})
        for n in 0, 1:
            lancer('plan', self.dossier, n)
            avancement = [float(x) for x in (self.dossier / 'avancement.txt').read_text().split()]
            self.assertEqual(avancement, sorted(avancement))
            self.assertEqual(max(x for x in avancement if x <= .2), .2)
            self.assertGreater(avancement[-1], .9)
        self.assertFalse(list(self.dossier.glob('*.source.*')))
        self.assertFalse(list(scripts.rglob('*.pyc')), 'rien ne doit être ajouté dans le launcher')
        lancer('verifier', self.dossier)
        lancer('assembler', self.dossier)
        self.assertEqual(json.loads((self.dossier / 'video.mp4.json').read_text()), {'images': 120})
        r = subprocess.run(['ffmpeg', '-v', 'error', '-i', self.dossier / 'video.mp4', '-vf', f'scale={L}:{H}:flags=area', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'], stdin=subprocess.DEVNULL, capture_output=True, check=True)
        rendue = np.frombuffer(r.stdout, np.uint8).reshape(-1, H, L, 3)
        for i in range(2, 118):
            # Chaque image à sa place : plus proche de la sienne que de la précédente.
            self.assertGreater(ecart(rendue[i], self.nettes[i]), ecart(rendue[i], self.nettes[i - 1]), f'image {i}')
        infos = subprocess.run(['ffmpeg', '-i', self.dossier / 'video.mp4'], stdin=subprocess.DEVNULL, capture_output=True).stderr.decode()
        self.assertRegex(infos, r'h264.*yuv420p\(tv.* 15 fps')


if __name__ == '__main__':
    unittest.main()
