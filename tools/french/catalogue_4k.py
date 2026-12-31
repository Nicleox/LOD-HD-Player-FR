"""Écrit launcher/pack4k.json : ce que le launcher télécharge et active du pack 4K de qmqz.

Le pack déplié et la liste des modules approuvés (scenery-seed.json, livrée avec LOD HD Player) suffisent : chaque module est retrouvé
par son empreinte. Les textures de personnages ne sont pas dans cette liste, elles sont retrouvées par leur nom (PERSONNAGES). Seuls les
fichiers des groupes proposés sont gardés. Les chapitres et le cinéma du pack restent dehors. Aucun fichier du pack n'est copié.

    python catalogue_4k.py <pack déplié> [--approuves scenery-seed.json]
"""
import argparse
import gzip
import hashlib
import json
import struct
import zipfile
import zlib
from io import BytesIO
from pathlib import Path

RACINE = Path(__file__).resolve().parents[2]
LANCEUR = RACINE / 'launcher'

# (propriété Java, dossier, module qui le lit)
TEXTURES = [('disc1.textures', 'Disc1-4K', 'disc1_scenery'), ('later.textures', 'Discs2-4-4K', 'later_scenery'), ('arena.textures', 'ArenaHD', 'seraphim_arenas')]
MODULE_TITRES = 'warp_fx'
# LOD HD Player les écarte : ils prenaient la place de ses modèles HD. Notre moteur donne la priorité au modèle HD
# (UserNpcReplacement.replacesAppearance), ils n'habillent donc que ceux qui n'en ont pas.
PERSONNAGES = {
    'disc1_npcs': 'Disc1NPCs-v01.jar', 'later_npcs': 'Discs2-4NPCs-v01.jar', 'seles_residents': 'SelesResidents-v02.jar',
    'fletz_residents': 'FletzResidents-v01.jar', 'donau_residents': 'DonauResidents-v01.jar', 'battle_actors': 'BattleActors-v01.jar',
}


def groupes(approuves):
    """Les groupes du contrat, dans son ordre, avec leurs modules."""
    par = lambda cle, valeur: [m['id'] for m in approuves if m.get(cle) == valeur]
    return {
        'decors': par('category', 'background'),
        'arenes': ['seraphim_arenas'],
        'monde': par('box', 'world_map'),
        'terrain': par('box', 'field_effects'),
        'reperes': ['hd_markers', 'save_point_fx'],
        'personnages': list(PERSONNAGES),
        'menus': ['hd_menus', 'hd_dialogue'],
        'combats': ['battle_hud_hd', 'battle_text'],
        'sorts': par('box', 'battle_spells'),
        'boss': par('box', 'battle_boss'),
        'ecran': ['screen_fx', 'transition_fx', 'addition_fx'],
        'titre': ['title_background_4k'],
    }


def mesure(chemin):
    sha, crc, n = hashlib.sha256(), 0, 0
    with open(chemin, 'rb') as f:
        while bloc := f.read(1 << 22):
            sha.update(bloc)
            crc = zlib.crc32(bloc, crc)
            n += len(bloc)
    return {'octets': n, 'sha256': sha.hexdigest(), 'crc32': f'{crc:08x}'}


def titres_francais(dossier=LANCEUR / 'titres'):
    liste = json.loads((dossier / 'titres.json').read_text(encoding='utf-8'))['titres']
    return {t['entree']: gzip.decompress((dossier / t['fichier']).read_bytes()) for t in liste}


def module_francais(origine, titres):
    """Le module avec nos titres. Ses entrées ne sont pas compressées : on remplace les octets et les sommes sur place, rien d'autre ne bouge.
    Titres.ps1 fait exactement la même chose, l'empreinte du résultat est donc connue d'avance."""
    sortie = bytearray(origine)
    with zipfile.ZipFile(BytesIO(origine)) as z:
        entrees = {e.filename: e for e in z.infolist()}
        centrale = z.start_dir
    for nom, contenu in titres.items():
        e = entrees[nom]
        if e.compress_type != zipfile.ZIP_STORED or e.flag_bits & 0x9 or e.file_size != len(contenu):
            raise SystemExit(f'{nom} : ce module ne se prête plus au remplacement sur place')
        n, m = struct.unpack_from('<HH', origine, e.header_offset + 26)
        debut = e.header_offset + 30 + n + m
        sortie[debut:debut + len(contenu)] = contenu
        struct.pack_into('<L', sortie, e.header_offset + 14, zlib.crc32(contenu))
    p = centrale
    while sortie[p:p + 4] == b'PK\x01\x02':
        n, m, c = struct.unpack_from('<HHH', sortie, p + 28)
        nom = sortie[p + 46:p + 46 + n].decode('utf-8')
        if nom in titres:
            struct.pack_into('<L', sortie, p + 16, zlib.crc32(titres[nom]))
        p += 46 + n + m + c
    controle_module(origine, bytes(sortie), titres)
    return bytes(sortie)


def controle_module(origine, produit, titres):
    with zipfile.ZipFile(BytesIO(origine)) as a, zipfile.ZipFile(BytesIO(produit)) as b:
        if a.namelist() != b.namelist() or b.testzip():
            raise SystemExit('Le module français est abîmé')
        for nom in a.namelist():
            if b.read(nom) != titres.get(nom, a.read(nom)):
                raise SystemExit(f'{nom} : contenu inattendu dans le module français')


def catalogue(pack, approuves, version, titres):
    par_empreinte = {m['sha256']: m['id'] for m in approuves}
    par_nom = {nom: i for i, nom in PERSONNAGES.items()}
    voulus = groupes(approuves)
    groupe_de = {i: g for g, ids in voulus.items() for i in ids}
    modules, fichiers = {}, []
    for jar in sorted((pack / 'mods').glob('*.jar')):
        m = mesure(jar)
        i = par_empreinte.get(m['sha256'], par_nom.get(jar.name))
        if i in groupe_de:
            modules[i] = f'mods/{jar.name}'
            fichiers.append({'chemin': modules[i], 'groupe': groupe_de[i], **m})
    manquants = sorted(set(groupe_de) - set(modules))
    if manquants:
        raise SystemExit('Modules approuvés absents du pack ou changés : ' + ', '.join(manquants))
    for _, dossier, module in TEXTURES:
        for f in sorted((pack / dossier).rglob('*')):
            if f.is_file():
                fichiers.append({'chemin': f.relative_to(pack).as_posix(), 'groupe': groupe_de[module], **mesure(f)})

    source = modules[MODULE_TITRES]
    francais = module_francais((pack / source).read_bytes(), titres)
    # Seul un dossier que LOD HD Player veut entier porte une liste de fichiers dans scenery-seed.json.
    entiers = {m['folder']['leaf'] for m in approuves if 'folder' in m}
    return {
        'schema': 1,
        'version': version,
        'groupes': [{'id': g, 'modules': ids, 'octets': sum(f['octets'] for f in fichiers if f['groupe'] == g)} for g, ids in voulus.items()],
        'modules': {i: modules[i] for ids in voulus.values() for i in ids},
        'options': {
            'textures': [{'propriete': p, 'dossier': d, 'module': m, 'entier': d in entiers} for p, d, m in TEXTURES],
            'module': 'scenery.module.{id}',
            'liste': 'scenery.managed',
            'encode': 'scenery.utf8.{propriete}',
        },
        'titres': {'module': MODULE_TITRES, 'source': source, 'chemin': source.removesuffix('.jar') + '-FR.jar', 'octets': len(francais), 'sha256': hashlib.sha256(francais).hexdigest()},
        'fichiers': fichiers,
    }


def texte(c):
    """Un fichier par ligne : une mise à jour du pack se relit dans l'historique."""
    lignes = ',\n'.join('    ' + json.dumps(f, ensure_ascii=False) for f in c['fichiers'])
    tete = json.dumps({k: v for k, v in c.items() if k != 'fichiers'}, ensure_ascii=False, indent=2)
    return tete[:-2] + ',\n  "fichiers": [\n' + lignes + '\n  ]\n}\n'


if __name__ == '__main__':
    a = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    a.add_argument('pack', type=Path)
    a.add_argument('--approuves', type=Path, default=RACINE / 'tools/release/scenery-seed.json')
    a = a.parse_args()
    version = json.loads((LANCEUR / 'versions.json').read_text(encoding='utf-8'))['composants']['pack4k']['version']
    c = catalogue(a.pack, json.loads(a.approuves.read_text(encoding='utf-8-sig'))['modules'], version, titres_francais())
    (LANCEUR / 'pack4k.json').write_text(texte(c), encoding='utf-8', newline='\n')
    print(f"{len(c['modules'])} modules, {len(c['fichiers'])} fichiers, {sum(f['octets'] for f in c['fichiers']) / 1e9:.2f} Go")
