"""Agrandit une cinématique plan par plan. Lancé par noyau/Cinematiques.ps1, qui décide de l'ordre, des pauses et des reprises.

  ameliorer.py controle                   vérifie que torch se sert de la carte graphique
  ameliorer.py plans DOSSIER              découpe images.rgba en plans, écrit video.json
  ameliorer.py plan DOSSIER N             nettoie puis agrandit le plan N, écrit NNN.mkv et son avancement dans avancement.txt
  ameliorer.py verifier DOSSIER           efface les plans déjà faits qui sont abîmés : ils seront refaits
  ameliorer.py assembler DOSSIER          réunit les plans dans video.mp4, écrit le nombre d'images dans video.mp4.json

DOSSIER porte le nom de la vidéo. Il contient images.rgba et images.rgba.json, faits par legend.game.fmv.VideoExport. Une vidéo que nettoyage.json
connaît est rendue sans ses doubles : 6 images pour 5, à 15 par seconde au lieu de 12,5 (voir nettoyer.py). --outils est le dossier installé, avec paquets/, seedvr2/ et modeles/.
Le programme s'arrête quand le processus --parent disparaît.
"""
import argparse
import ctypes
import io
import json
import os
import re
import runpy
import shutil
import site
import subprocess
import sys
import threading
import time
from pathlib import Path

# Lancé avec -I, Python ne regarde pas dans le dossier du programme.
sys.path.append(str(Path(__file__).resolve().parent))

MODELE = 'seedvr2_ema_7b_fp8_e4m3fn_mixed_block35_fp16.safetensors'
# Essayés sur 16 Go de mémoire vidéo : des carreaux de 1024 la remplissent, et Windows se met alors à ramer sans rien dire.
REGLAGES = [
    '--output_format', 'png', '--dit_model', MODELE,
    '--batch_size', '45', '--uniform_batch_size', '--temporal_overlap', '4', '--latent_noise_scale', '0.15',
    '--dit_offload_device', 'cpu', '--vae_offload_device', 'cpu', '--blocks_to_swap', '16',
    '--vae_encode_tiled', '--vae_encode_tile_size', '512', '--vae_encode_tile_overlap', '64',
    '--vae_decode_tiled', '--vae_decode_tile_size', '512', '--vae_decode_tile_overlap', '64',
]
# Part du nettoyage dans le temps d'un plan, à peu près
NETTOYAGE = .2
# Au-delà, le plan entier ne tient plus en mémoire à la fin du calcul : il passe par morceaux de quatre groupes.
PLAN_LONG = 250
MORCEAU = 164
SANS_FENETRE = getattr(subprocess, 'CREATE_NO_WINDOW', 0)


# ---- ffmpeg ----

PROGRAMME = None


def trouver_ffmpeg(outils):
    """Celui du paquet installé et contrôlé, aucun autre. imageio_ffmpeg accepterait aussi une variable d'environnement ou le PATH."""
    trouves = [f for f in (outils / 'paquets' / 'imageio_ffmpeg' / 'binaries').glob('ffmpeg-*') if f.is_file() and f.stat().st_size]
    if len(trouves) != 1:
        raise RuntimeError('ffmpeg manque dans cinematiques-outils : il faut réinstaller les outils')
    return str(trouves[0])


def ffmpeg(dossier, *arguments, sortie=None):
    """Toujours lancé dans le dossier avec des noms courts : ses listes n'aiment ni les apostrophes ni les accents."""
    r = subprocess.run([PROGRAMME, '-nostdin', '-v', 'error', '-y', *map(str, arguments)], cwd=dossier, stdin=subprocess.DEVNULL, stdout=sortie or subprocess.DEVNULL,
                       stderr=subprocess.PIPE, creationflags=SANS_FENETRE)
    if r.returncode:
        raise RuntimeError('ffmpeg : ' + r.stderr.decode('utf-8', 'replace')[-1500:])
    return r.stdout.decode('utf-8', 'replace') if sortie else ''


def compter(dossier, fichier, strict=False):
    """Le nombre d'images vraiment lisibles, pas celui que le fichier annonce. Strict : une image abîmée est une erreur, au lieu d'être rattrapée."""
    lignes = ffmpeg(dossier, *(['-xerror', '-err_detect', 'explode'] if strict else []), '-i', fichier, '-map', '0:v', '-f', 'framemd5', '-', sortie=subprocess.PIPE).splitlines()
    return sum(1 for ligne in lignes if ligne and ligne[0] != '#')


# ---- Plans ----

def couper(scores):
    """Les plans [début, fin[, à partir du changement mesuré entre chaque image et la précédente."""
    coupes = [0]
    for i, score in enumerate(scores):
        # Une vraie coupe est un pic isolé. Un éclair ou un mouvement rapide dure plusieurs images.
        voisins = scores[max(0, i - 4):i] + scores[i + 1:i + 5]
        if score > .16 and score > 2.2 * (sum(voisins) / len(voisins)) and i - coupes[-1] >= 12 and len(scores) - i >= 12:
            coupes.append(i)
    return list(zip(coupes, coupes[1:] + [len(scores)]))


def lire(chemin):
    return json.loads(chemin.read_text(encoding='utf-8'))


def ecrire(chemin, objet):
    temporaire = chemin.with_name(chemin.name + '.tmp')
    temporaire.write_text(json.dumps(objet), encoding='utf-8')
    os.replace(temporaire, chemin)


def entree(infos, debut=0):
    """Les options pour lire les images brutes à partir de l'une d'elles."""
    return ['-f', 'rawvideo', '-pix_fmt', 'rgba', '-s', f"{infos['width']}x{infos['height']}", '-r', infos['rate'],
            '-skip_initial_bytes', debut * infos['width'] * infos['height'] * 4, '-i', 'images.rgba']


def mesures(nom, images):
    """Ce qu'il faut pour enlever les doubles d'une vidéo (voir nettoyer.py). None si elle n'en a pas, ou si ce ne sont pas ces disques."""
    t = lire(Path(__file__).with_name('nettoyage.json')).get(nom)
    return t if t and t['images'] == images else None


def rendues(t):
    return t['images'] * 6 // 5


def morceaux(t):
    """Les plans [début, fin[ d'une vidéo sans doubles."""
    return list(zip(t['morceaux'], t['morceaux'][1:] + [rendues(t)]))


def plans(dossier):
    infos = lire(dossier / 'images.rgba.json')
    # Des plans faits avec un autre découpage n'iraient pas avec celui-ci.
    for f in dossier.glob('[0-9][0-9][0-9].mkv'):
        f.unlink()
    if t := mesures(dossier.name, infos['frames']):
        attendu, taille = infos['frames'] * infos['width'] * infos['height'] * 4, (dossier / 'images.rgba').stat().st_size
        if taille != attendu:
            raise RuntimeError(f'images.rgba fait {taille} octets au lieu de {attendu}')
        ecrire(dossier / 'video.json', {'largeur': infos['width'], 'hauteur': infos['height'], 'cadence': '15/1', 'disque': infos['frames'], 'images': rendues(t),
                                        'plans': [{'debut': a, 'fin': b} for a, b in morceaux(t)]})
        return
    # Sans format imposé, le canal de transparence compte dans le score, et des coupes sont manquées.
    texte = ffmpeg(dossier, *entree(infos), '-vf', "scale=320:224,format=rgb24,select='gte(scene,0)',metadata=print:file=-", '-f', 'null', '-', sortie=subprocess.PIPE)
    scores = [float(x) for x in re.findall(r'scene_score=([0-9.]+)', texte)]
    if len(scores) != infos['frames']:
        raise RuntimeError(f"{len(scores)} images lues au lieu de {infos['frames']}")
    ecrire(dossier / 'video.json', {'largeur': infos['width'], 'hauteur': infos['height'], 'cadence': infos['rate'], 'disque': infos['frames'], 'images': infos['frames'],
                                    'plans': [{'debut': a, 'fin': b} for a, b in couper(scores)]})


# ---- Agrandissement ----

def tailles(largeur, hauteur):
    """La taille donnée au modèle et la hauteur qu'il doit rendre. Les vidéos larges ont des points deux fois trop étroits."""
    if largeur == 320:
        return (largeur, hauteur), hauteur * 4
    return (largeur, hauteur * 2), hauteur * 4


def noter(avancement, fraction):
    """Refermé à chaque fois : sous Windows, le launcher ne peut pas lire un fichier que l'on garde ouvert."""
    with open(avancement, 'a', encoding='ascii') as f:
        f.write(f'{fraction:.4f}\n')


class Journal(io.TextIOBase):
    """Reçoit ce que SeedVR2 affiche : le garde dans un fichier, et en tire l'avancement."""

    # Part de chaque phase dans le temps de calcul, à peu près
    PHASES = {'Encoding': (0, .15), 'Upscaling': (.15, .45), 'Decoding': (.6, .35), 'Post-processing': (.95, .05)}

    def __init__(self, journal, avancement, debut=0):
        self.journal, self.avancement, self.debut = journal, avancement, debut
        self.reste, self.morceau, self.morceaux = '', 1, 1

    def writable(self):
        return True

    def write(self, texte):
        self.journal.write(texte)
        self.journal.flush()
        *lignes, self.reste = (self.reste + texte).split('\n')
        for ligne in lignes:
            if m := re.search(r'Chunk (\d+)/(\d+)', ligne):
                self.morceau, self.morceaux = int(m[1]), int(m[2])
            elif m := re.search(r'(Encoding|Upscaling|Decoding|Post-processing) batch (\d+)/(\d+)', ligne):
                debut, part = self.PHASES[m[1]]
                self.noter((self.morceau - 1 + debut + part * (int(m[2]) - 1) / int(m[3])) / self.morceaux)
        return len(texte)

    def flush(self):
        self.journal.flush()

    def noter(self, fraction):
        noter(self.avancement, self.debut + (1 - self.debut) * fraction)


def couper_reseau():
    """SeedVR2 sait télécharger un modèle, et ses bibliothèques parlent à Hugging Face. Tout est déjà là : rien ne doit sortir."""
    def garde(evenement, _):
        if evenement in ('socket.connect', 'socket.getaddrinfo', 'socket.sendto'):
            raise OSError('Le réseau est coupé pendant le calcul.')
    sys.addaudithook(garde)


def ecrire_png_partout():
    """Sous Windows, cv2.imwrite ne sait pas écrire dans un dossier dont le nom a un accent."""
    try:
        import cv2
    except ImportError:
        return

    def imwrite(chemin, image, parametres=()):
        bon, octets = cv2.imencode('.png', image, parametres)
        if bon:
            Path(chemin).write_bytes(octets)
        return bon
    cv2.imwrite = imwrite


def seedvr2(outils, dossier, source, sortie, hauteur, images, journal):
    ecrire_png_partout()
    programme = outils / 'seedvr2' / 'inference_cli.py'
    sys.argv = [str(programme), source, '--output', sortie, '--model_dir', str(outils / 'modeles'), '--resolution', str(hauteur), *REGLAGES,
                *(['--chunk_size', str(MORCEAU)] if images > PLAN_LONG else [])]
    os.chdir(dossier)
    affichages = sys.stdout, sys.stderr
    sys.stdout = sys.stderr = journal
    try:
        runpy.run_path(str(programme), run_name='__main__')
    except SystemExit as e:
        if e.code:
            raise RuntimeError(f'SeedVR2 a échoué ({e.code})') from None
    finally:
        sys.stdout, sys.stderr = affichages


def nettoyer_plan(dossier, infos, t, debut, fin):
    """Les images du plan sans leurs doubles. Chaque étape finie est notée : un long silence voudrait dire que le calcul est bloqué."""
    # Python rangerait une copie compilée dans launcher/, où il n'y a que des fichiers livrés.
    avant, sys.dont_write_bytecode = sys.dont_write_bytecode, True
    try:
        import nettoyer
    finally:
        sys.dont_write_bytecode = avant
    n = nettoyer.Nettoyage(dossier, infos, t)
    etapes, faites = sum(map(len, n.etapes(debut, fin))), 0

    def avance():
        nonlocal faites
        faites += 1
        noter(dossier / 'avancement.txt', NETTOYAGE * faites / etapes)
    n.avance = avance
    return n.images(debut, fin)


def plan(outils, dossier, numero):
    video = lire(dossier / 'video.json')
    infos = lire(dossier / 'images.rgba.json')
    debut, fin = video['plans'][numero]['debut'], video['plans'][numero]['fin']
    images = fin - debut
    nom = f'{numero:03}'
    source, sortie, partiel = f'{nom}.source.mkv', f'{nom}.images', f'{nom}.part.mkv'
    shutil.rmtree(dossier / sortie, ignore_errors=True)
    (dossier / 'avancement.txt').unlink(missing_ok=True)
    (largeur, hauteur), rendu = tailles(video['largeur'], video['hauteur'])

    vers_source = ['-vf', f'scale={largeur}:{hauteur}:flags=lanczos', '-c:v', 'ffv1', '-pix_fmt', 'bgr0', source]
    t = mesures(dossier.name, infos['frames'])
    if t:
        nettes = nettoyer_plan(dossier, infos, t, debut, fin)
        brut = f'{nom}.source.rgb'
        nettes.tofile(dossier / brut)
        del nettes
        ffmpeg(dossier, '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f"{infos['width']}x{infos['height']}", '-r', video['cadence'], '-i', brut, *vers_source)
        (dossier / brut).unlink()
    else:
        ffmpeg(dossier, *entree(infos, debut), '-frames:v', images, *vers_source)
    couper_reseau()
    with open(dossier / 'journal.txt', 'a', encoding='utf-8') as f:
        seedvr2(outils, dossier, source, sortie, rendu, images, Journal(f, dossier / 'avancement.txt', NETTOYAGE if t else 0))

    fichiers = sorted((dossier / sortie).rglob('*.png'))
    if len(fichiers) != images:
        raise RuntimeError(f'{len(fichiers)} images rendues au lieu de {images}')
    liste = f'{nom}.txt'
    (dossier / liste).write_text(''.join(f"file '{f.relative_to(dossier).as_posix()}'\n" for f in fichiers), encoding='ascii')
    ffmpeg(dossier, '-r', video['cadence'], '-f', 'concat', '-safe', '0', '-i', liste, '-r', video['cadence'], '-c:v', 'libx264rgb', '-crf', '0', '-preset', 'veryfast', partiel)
    if (n := compter(dossier, partiel)) != images:
        raise RuntimeError(f'{n} images assemblées au lieu de {images}')
    os.replace(dossier / partiel, dossier / f'{nom}.mkv')
    shutil.rmtree(dossier / sortie, ignore_errors=True)
    for f in source, liste:
        (dossier / f).unlink()


def verifier(dossier):
    """Une coupure de courant peut laisser un plan du bon nom mais vide ou coupé."""
    for numero, p in enumerate(lire(dossier / 'video.json')['plans']):
        fichier = dossier / f'{numero:03}.mkv'
        if not fichier.exists():
            continue
        try:
            bon = compter(dossier, fichier.name, strict=True) == p['fin'] - p['debut']
        except RuntimeError:
            bon = False
        if not bon:
            fichier.unlink()


def assembler(dossier):
    video = lire(dossier / 'video.json')
    (dossier / 'video.txt').write_text(''.join(f"file '{n:03}.mkv'\n" for n in range(len(video['plans']))), encoding='ascii')
    # Le lecteur du jeu suppose la matrice BT.601 : une autre décalerait les couleurs.
    ffmpeg(dossier, '-f', 'concat', '-safe', '0', '-i', 'video.txt', '-vf', 'scale=out_color_matrix=bt601:out_range=tv,format=yuv420p', '-an', '-r', video['cadence'],
           '-c:v', 'libx264', '-crf', '15', '-preset', 'slow', '-g', '30', '-movflags', '+faststart', 'video.mp4')
    ecrire(dossier / 'video.mp4.json', {'images': compter(dossier, 'video.mp4')})


def controle():
    couper_reseau()
    import cv2  # noqa: F401
    import torch
    if not torch.cuda.is_available():
        raise RuntimeError('torch ne trouve pas la carte graphique')
    # Une carte trop ancienne est vue, mais son premier calcul échoue.
    x = torch.ones(8, 8, device='cuda')
    if (x @ x).sum().item() != 512:
        raise RuntimeError('la carte graphique calcule mal')
    print(torch.__version__, torch.cuda.get_device_name(0))


# ---- Départ ----

def preparer(outils):
    """Les bibliothèques installées à part, et tous leurs fichiers de travail dans le même dossier plutôt que dans le profil de l'utilisateur."""
    temporaire = outils / 'tmp'
    temporaire.mkdir(parents=True, exist_ok=True)
    for nom in 'TEMP', 'TMP', 'TMPDIR', 'HF_HOME', 'TORCH_HOME', 'MPLCONFIGDIR', 'XDG_CACHE_HOME', 'CUDA_CACHE_PATH':
        os.environ[nom] = str(temporaire)
    for nom in 'HF_HUB_OFFLINE', 'TRANSFORMERS_OFFLINE', 'HF_HUB_DISABLE_TELEMETRY', 'DISABLE_TELEMETRY':
        os.environ[nom] = '1'
    site.addsitedir(str(outils / 'paquets'))


def surveiller_parent(pid):
    """Si le launcher disparaît sans prévenir, personne d'autre n'arrêterait ce calcul de plusieurs heures."""
    def attendre():
        if os.name == 'nt':
            noyau = ctypes.WinDLL('kernel32')
            noyau.OpenProcess.restype = ctypes.c_void_p
            poignee = noyau.OpenProcess(0x100000, False, pid)
            if poignee:
                noyau.WaitForSingleObject(ctypes.c_void_p(poignee), 0xFFFFFFFF)
        else:
            while os.getppid() == pid:
                time.sleep(1)
        os._exit(3)
    threading.Thread(target=attendre, daemon=True).start()


def main():
    global PROGRAMME
    p = argparse.ArgumentParser()
    p.add_argument('commande', choices=['controle', 'plans', 'plan', 'verifier', 'assembler'])
    p.add_argument('dossier', nargs='?', type=Path)
    p.add_argument('numero', nargs='?', type=int)
    p.add_argument('--outils', type=Path, required=True)
    p.add_argument('--parent', type=int, required=True)
    a = p.parse_args()
    surveiller_parent(a.parent)
    outils = a.outils.resolve()
    preparer(outils)
    PROGRAMME = trouver_ffmpeg(outils)
    if os.name == 'nt':
        ctypes.windll.kernel32.SetThreadExecutionState(0x80000001)  # pas de veille tant que ce programme tourne
    if a.commande == 'controle':
        controle()
        return
    dossier = a.dossier.resolve()
    if a.commande == 'plans':
        plans(dossier)
    elif a.commande == 'plan':
        plan(outils, dossier, a.numero)
    elif a.commande == 'verifier':
        verifier(dossier)
    else:
        assembler(dossier)


if __name__ == '__main__':
    main()
