"""Tests de launcher/cinematiques/ameliorer.py, sans carte graphique : un faux SeedVR2 agrandit avec ffmpeg. python -m unittest discover -s tools/french"""
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[2] / 'launcher' / 'cinematiques' / 'ameliorer.py'
sys.path.insert(0, str(SCRIPT.parent))
import ameliorer  # noqa: E402

FAUX_SEEDVR2 = r'''
import json, os, socket, subprocess, sys
from pathlib import Path
a = dict(zip(sys.argv[2::1], sys.argv[3::1]))
mode = Path(__file__).with_name('mode.txt').read_text()
Path(__file__).with_name('appel.json').write_text(json.dumps(sys.argv[1:]))
if mode == 'reseau':
    socket.create_connection(('127.0.0.1', 9))
if mode == 'attente':
    import time
    print('faux calcul', flush=True)
    time.sleep(60)
for phase in 'Encoding', 'Upscaling', 'Decoding', 'Post-processing':
    print(f'\U0001f3a8 {phase} batch 1/2', flush=True)
    print(f'\U0001f3a8 {phase} batch 2/2', flush=True)
d = Path(a['--output']).resolve() / Path(sys.argv[1]).stem
d.mkdir(parents=True)
subprocess.run(['ffmpeg', '-v', 'error', '-i', sys.argv[1], '-vf', f"scale=-2:{a['--resolution']}:flags=neighbor", '-start_number', '0', str(d / 'x_%06d.png')], check=True, stdin=subprocess.DEVNULL)
if mode == 'manque':
    (d / 'x_000003.png').unlink()
sys.exit(1 if mode == 'echec' else 0)
'''


class Coupes(unittest.TestCase):
    def test_un_pic_isole_est_une_coupe(self):
        self.assertEqual(ameliorer.couper([0] * 20 + [.5] + [.01] * 19), [(0, 20), (20, 40)])

    def test_un_mouvement_rapide_n_en_est_pas_une(self):
        self.assertEqual(ameliorer.couper([0] * 20 + [.3] * 6 + [0] * 20), [(0, 46)])

    def test_pas_de_plan_de_moins_de_douze_images(self):
        self.assertEqual(ameliorer.couper([0] * 11 + [.5] + [0] * 28), [(0, 40)])
        self.assertEqual(ameliorer.couper([0] * 12 + [.5] + [0] * 27), [(0, 12), (12, 40)])
        self.assertEqual(ameliorer.couper([0] * 29 + [.5] + [0] * 10), [(0, 40)])
        self.assertEqual(ameliorer.couper([0] * 20 + [.5] + [0] * 5 + [.9] + [0] * 20), [(0, 20), (20, 47)])

    def test_un_faible_changement_n_en_est_pas_une(self):
        self.assertEqual(ameliorer.couper([0] * 20 + [.15] + [0] * 20), [(0, 41)])

    def test_une_seule_image(self):
        self.assertEqual(ameliorer.couper([0]), [(0, 1)])


class Reglages(unittest.TestCase):
    def test_les_videos_larges_retrouvent_leur_forme(self):
        self.assertEqual(ameliorer.tailles(320, 224), ((320, 224), 896))
        self.assertEqual(ameliorer.tailles(640, 224), ((640, 448), 896))
        self.assertEqual(ameliorer.tailles(640, 192), ((640, 384), 768))

    def test_l_avancement_vient_des_phases_et_des_morceaux(self):
        with tempfile.TemporaryDirectory() as d:
            avancement = Path(d) / 'a.txt'
            j = ameliorer.Journal(io.StringIO(), avancement)
            j.write('Encoding batch 1/2\nautre\nUpsca')
            j.write('ling batch 2/2\nChunk 2/4: 164 new\nDecoding batch 1/4\n')
            self.assertEqual([float(x) for x in avancement.read_text().split()], [0, .375, .4])


@unittest.skipUnless(shutil.which('ffmpeg'), 'ffmpeg manque')
class Traitement(unittest.TestCase):
    """Une vidéo de deux plans dans un dossier au nom difficile."""

    def setUp(self):
        self.temporaire = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporaire.cleanup)
        racine = Path(self.temporaire.name) / "l'essai é"
        self.outils = racine / 'outils'
        self.binaires = self.outils / 'paquets' / 'imageio_ffmpeg' / 'binaries'
        self.binaires.mkdir(parents=True)
        (self.binaires / 'README.md').write_text('x')
        self.programme = self.binaires / 'ffmpeg-essai-v1'
        self.programme.symlink_to(shutil.which('ffmpeg'))
        (self.outils / 'seedvr2').mkdir()
        (self.outils / 'seedvr2' / 'inference_cli.py').write_text(FAUX_SEEDVR2, encoding='utf-8')
        self.mode('')
        self.dossier = racine / 'OPENH'
        self.dossier.mkdir()
        self.images(20, 15)

    def mode(self, mode):
        (self.outils / 'seedvr2' / 'mode.txt').write_text(mode)

    def images(self, premier, second, largeur=320, hauteur=224):
        """Un plan bleu puis un plan orange, de plus en plus clairs."""
        with open(self.dossier / 'images.rgba', 'wb') as f:
            for i in range(premier):
                f.write(bytes((10, 20, 60 + i % 50, 255)) * largeur * hauteur)
            for i in range(second):
                f.write(bytes((200, 120 + i, 10, 255)) * largeur * hauteur)
        (self.dossier / 'images.rgba.json').write_text(json.dumps({'width': largeur, 'height': hauteur, 'frames': premier + second, 'rate': '25/2'}))

    def lancer(self, *arguments, code=0):
        r = subprocess.run([sys.executable, '-I', '-X', 'utf8', SCRIPT, *map(str, arguments), '--outils', self.outils, '--parent', str(os.getpid())], stdin=subprocess.DEVNULL, capture_output=True, timeout=120)
        erreur = r.stderr.decode('utf-8', 'replace')
        self.assertEqual(r.returncode, code, erreur)
        return erreur

    def couleurs(self, fichier):
        r = subprocess.run(['ffmpeg', '-v', 'error', '-i', fichier, '-vf', 'format=rgb24,crop=1:1', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'], cwd=self.dossier, stdin=subprocess.DEVNULL, capture_output=True, check=True)
        return [tuple(r.stdout[i:i + 3]) for i in range(0, len(r.stdout), 3)]

    def test_du_decoupage_a_la_video(self):
        self.lancer('plans', self.dossier)
        video = json.loads((self.dossier / 'video.json').read_text())
        self.assertEqual(video, {'largeur': 320, 'hauteur': 224, 'cadence': '25/2', 'disque': 35, 'images': 35, 'plans': [{'debut': 0, 'fin': 20}, {'debut': 20, 'fin': 35}]})

        self.lancer('plan', self.dossier, 0)
        self.lancer('plan', self.dossier, 1)
        couleurs = self.couleurs('000.mkv') + self.couleurs('001.mkv')
        self.assertEqual(couleurs, [(10, 20, 60 + i) for i in range(20)] + [(200, 120 + i, 10) for i in range(15)])
        self.assertEqual(sorted(f.name for f in self.dossier.iterdir()),
                         ['000.mkv', '001.mkv', 'avancement.txt', 'images.rgba', 'images.rgba.json', 'journal.txt', 'video.json'])

        self.lancer('assembler', self.dossier)
        self.assertEqual(json.loads((self.dossier / 'video.mp4.json').read_text()), {'images': 35})
        for obtenue, attendue in zip(self.couleurs('video.mp4'), couleurs, strict=True):
            for x, y in zip(obtenue, attendue):
                self.assertLessEqual(abs(x - y), 4)
        infos = subprocess.run(['ffmpeg', '-i', self.dossier / 'video.mp4'], stdin=subprocess.DEVNULL, capture_output=True).stderr.decode()
        self.assertRegex(infos, r'h264.*yuv420p\(tv, (bt470bg|smpte170m).*1280x896.*12\.50? fps')

    def test_une_coupe_discrete_est_vue(self):
        with open(self.dossier / 'images.rgba', 'wb') as f:
            for gris in [100] * 20 + [120] * 15:
                f.write(bytes((gris, gris, gris, 255)) * 320 * 224)
        self.lancer('plans', self.dossier)
        self.assertEqual(json.loads((self.dossier / 'video.json').read_text())['plans'], [{'debut': 0, 'fin': 20}, {'debut': 20, 'fin': 35}])

    def test_les_reglages_donnes_a_seedvr2(self):
        self.images(300, 0, 32, 16)
        self.lancer('plans', self.dossier)
        self.lancer('plan', self.dossier, 0)
        appel = json.loads((self.outils / 'seedvr2' / 'appel.json').read_text())
        for option, valeur in (('--batch_size', '45'), ('--latent_noise_scale', '0.15'), ('--chunk_size', '164'), ('--dit_model', ameliorer.MODELE), ('--resolution', '64')):
            self.assertEqual(appel[appel.index(option) + 1], valeur)
        self.images(250, 0, 32, 16)
        self.lancer('plans', self.dossier)
        self.lancer('plan', self.dossier, 0)
        self.assertNotIn('--chunk_size', json.loads((self.outils / 'seedvr2' / 'appel.json').read_text()))

    def test_un_plan_rate_ne_laisse_pas_de_resultat_et_peut_reprendre(self):
        self.lancer('plans', self.dossier)
        for mode, texte in (('echec', 'SeedVR2 a échoué'), ('manque', '19 images rendues au lieu de 20'), ('reseau', 'Le réseau est coupé')):
            self.mode(mode)
            self.assertIn(texte, self.lancer('plan', self.dossier, 0, code=1))
            self.assertFalse((self.dossier / '000.mkv').exists())
        self.mode('')
        self.lancer('plan', self.dossier, 0)
        self.assertEqual(len(self.couleurs('000.mkv')), 20)

    def test_les_plans_abimes_sont_enleves_les_bons_restent(self):
        self.lancer('plans', self.dossier)
        self.lancer('verifier', self.dossier)
        self.lancer('plan', self.dossier, 0)
        self.lancer('plan', self.dossier, 1)
        bons = [(self.dossier / f'{n:03}.mkv').read_bytes() for n in range(2)]
        self.lancer('verifier', self.dossier)
        self.assertEqual([(self.dossier / f'{n:03}.mkv').read_bytes() for n in range(2)], bons)
        milieu = len(bons[0]) // 2
        # Vide, coupé, rempli de zéros, abîmé au milieu, ou le plan d'un autre
        for abime in b'', bons[0][:milieu], bytes(len(bons[0])), bons[0][:milieu] + bytes(400) + bons[0][milieu + 400:], bons[1]:
            (self.dossier / '000.mkv').write_bytes(abime)
            self.lancer('verifier', self.dossier)
            self.assertEqual([(self.dossier / f'{n:03}.mkv').exists() for n in range(2)], [False, True])

    def test_seul_le_ffmpeg_du_paquet_installe_est_accepte(self):
        """Ni celui du PATH, ni celui que désigne la variable d'imageio_ffmpeg."""
        self.programme.unlink()
        os.environ['IMAGEIO_FFMPEG_EXE'] = shutil.which('ffmpeg')
        self.addCleanup(os.environ.pop, 'IMAGEIO_FFMPEG_EXE')
        # Le vrai paquet se rabat lui aussi sur le PATH.
        (self.binaires.parent / '__init__.py').write_text("def get_ffmpeg_exe():\n    return 'ffmpeg'\n")
        self.assertIn('ffmpeg manque dans cinematiques-outils', self.lancer('plans', self.dossier, code=1))
        self.assertFalse((self.dossier / 'video.json').exists())
        self.assertIn('ffmpeg manque dans cinematiques-outils', self.lancer('controle', code=1))

    def test_des_images_coupees_sont_vues(self):
        with open(self.dossier / 'images.rgba', 'r+b') as f:
            f.truncate(30 * 320 * 224 * 4)
        self.assertIn('30 images lues au lieu de 35', self.lancer('plans', self.dossier, code=1))

    def test_s_arrete_quand_celui_qui_l_a_lance_disparait(self):
        self.lancer('plans', self.dossier)
        self.mode('attente')
        # Un intermédiaire lance le calcul puis s'en va. La lecture ne finit que quand plus personne ne tient la sortie.
        intermediaire = "import os, subprocess, sys, time; subprocess.Popen(sys.argv[1:] + [str(os.getpid())], stdin=subprocess.DEVNULL); time.sleep(2)"
        debut = time.monotonic()
        subprocess.run([sys.executable, '-c', intermediaire, sys.executable, '-I', SCRIPT, 'plan', self.dossier, '0', '--outils', self.outils, '--parent'], stdin=subprocess.DEVNULL, capture_output=True, timeout=30)
        self.assertLess(time.monotonic() - debut, 20)
        self.assertFalse((self.dossier / '000.mkv').exists())
        self.assertIn('faux calcul', (self.dossier / 'journal.txt').read_text(encoding='utf-8'))


if __name__ == '__main__':
    unittest.main()
