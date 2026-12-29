"""Pour le mainteneur : refait, dans launcher/cinematiques, dependances.txt et la partie « paquets » de outils.json à partir de demande.txt.

usage : python tools/french/verrouiller.py [versions.txt]
versions.txt : la sortie de « uv pip freeze » d'un environnement éprouvé, pour verrouiller exactement les mêmes versions. Demande uv et un accès à Internet.
"""
import io
import json
import re
import subprocess
import sys
import tempfile
import tomllib
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

CINEMATIQUES = Path(__file__).resolve().parents[2] / 'launcher' / 'cinematiques'
PYTHON = '3.12'


class Distant(io.RawIOBase):
    """Lit un morceau d'un fichier en ligne, pour connaître le contenu d'une archive sans la télécharger."""

    def __init__(self, url, taille):
        self.url, self.taille, self.place = url, taille, 0

    def seekable(self): return True
    def readable(self): return True
    def tell(self): return self.place

    def seek(self, n, d=0):
        self.place = n + (0, self.place, self.taille)[d]
        return self.place

    def readinto(self, tampon):
        fin = min(self.taille, self.place + len(tampon))
        if fin <= self.place:
            return 0
        demande = urllib.request.Request(self.url, headers={'Range': f'bytes={self.place}-{fin - 1}'})
        with urllib.request.urlopen(demande) as r:
            if r.status != 206:
                raise OSError(f'pas de lecture partielle : {self.url}')
            octets = r.read()
        tampon[:len(octets)] = octets
        self.place += len(octets)
        return len(octets)


def rang(nom):
    """La roue que uv choisirait pour Windows x64 : la plus précise d'abord. None si elle ne va pas."""
    python, abi, plateforme = nom[:-4].rsplit('-', 3)[1:]
    pythons = python.split('.')
    if plateforme == 'win_amd64':
        if 'cp312' in pythons and abi == 'cp312':
            return 0
        if abi == 'abi3' and any(re.fullmatch(r'cp3\d+', p) and int(p[3:]) <= 12 for p in pythons):
            return 1
        return 2 if 'py3' in pythons and abi == 'none' else None
    return 3 if plateforme == 'any' and abi == 'none' and 'py3' in pythons else None


def nom_de(url):
    return urllib.parse.unquote(url.rsplit('/', 1)[1])


def choisir(paquet):
    roues = [(rang(nom_de(r['url'])), r) for r in paquet.get('wheels', [])]
    roues = sorted((x for x in roues if x[0] is not None), key=lambda x: x[0])
    if not roues:
        raise SystemExit(f"{paquet['name']} : aucune roue pour Windows, il faudrait le compiler chez l'utilisateur")
    return roues[0][1]


def main():
    with tempfile.TemporaryDirectory() as d:
        sortie = Path(d) / 'pylock.toml'
        contraintes = ['--constraint', sys.argv[1]] if len(sys.argv) > 1 else []
        subprocess.run(['uv', 'pip', 'compile', CINEMATIQUES / 'demande.txt', *contraintes, '--python-platform', 'x86_64-pc-windows-msvc', '--python-version', PYTHON,
                        '--torch-backend', 'cu128', '--only-binary', ':all:', '--format', 'pylock.toml', '--quiet', '-o', sortie], check=True, stdout=subprocess.DEVNULL)
        verrou = tomllib.loads(sortie.read_text(encoding='utf-8'))
    paquets, lignes, installes, profondeur = [], [], 0, 0
    for p in verrou['packages']:
        roue = choisir(p)
        taille = roue.get('size')
        if not taille:
            with urllib.request.urlopen(urllib.request.Request(roue['url'], method='HEAD')) as r:
                taille = int(r.headers['Content-Length'])
        with zipfile.ZipFile(io.BufferedReader(Distant(roue['url'], taille), 1 << 16)) as z:
            installes += sum(i.file_size for i in z.infolist())
            profondeur = max(profondeur, *(len(i.filename) for i in z.infolist()))
        sha = roue['hashes']['sha256']
        paquets.append({'nom': nom_de(roue['url']), 'url': roue['url'], 'octets': taille, 'sha256': sha})
        lignes.append(f"{p['name']}=={p['version']} --hash=sha256:{sha}\n")
        print(p['name'], p['version'], taille, flush=True)
    # Le plus gros d'abord : la suite passe vite, et un manque de place se voit au début.
    paquets.sort(key=lambda p: -p['octets'])
    outils = json.loads((CINEMATIQUES / 'outils.json').read_text(encoding='utf-8'))
    outils.update(paquets=paquets, installe={'paquets': installes, 'cheminLePlusLong': profondeur})
    (CINEMATIQUES / 'outils.json').write_text(json.dumps(outils, indent=1, ensure_ascii=False) + '\n', encoding='utf-8', newline='\n')
    (CINEMATIQUES / 'dependances.txt').write_text('# Fait par tools/french/verrouiller.py, ne pas modifier à la main.\n' + ''.join(lignes), encoding='utf-8', newline='\n')
    print(len(paquets), 'paquets,', sum(p['octets'] for p in paquets), 'octets à télécharger,', installes, 'installés, chemin le plus long', profondeur)


if __name__ == '__main__':
    main()
