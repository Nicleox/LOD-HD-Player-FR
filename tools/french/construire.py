"""Construit l'archive publiée, le versions.json publié et SHA256SUMS.txt. Ne publie rien.

    python3 tools/french/construire.py <version> <dossier de sortie neuf>

Compile d'abord le moteur en notant son commit : gradlew clean jar -PbuildCommit=<commit entier de HEAD>
"""
import argparse
import getpass
import hashlib
import io
import ipaddress
import json
import platform
import re
import subprocess
import sys
import tarfile
import zipfile
import zlib
from datetime import date
from pathlib import Path

DEPOT = Path(__file__).resolve().parents[2]
MOTEUR = 'build/libs/lod-game-snapshot.jar'
SOURCES_MOTEUR = ('src/main', 'build.gradle', 'settings.gradle', 'gradle')
BOM = b'\xef\xbb\xbf'

LANGUES = tuple(f'lang/{n}.fr.lang' for n in ('core', 'lod', 'turnorder', 'unpacker'))
CMD = 'launcher/Legend of Dragoon FR.cmd'
OBLIGATOIRES = (
    CMD, 'LISEZ-MOI.txt', 'LICENSE', 'CREDITS', 'THIRD_PARTY.md', *LANGUES, 'launcher/CONTRAT.md', 'launcher/versions.json', 'launcher/pack4k.json',
    'launcher/Tache.ps1', 'launcher/Fenetre.ps1', 'launcher/FenetreLogique.ps1', 'launcher/Fenetre.xaml', 'launcher/Style.xaml',
    *(f'launcher/noyau/{n}.ps1' for n in ('Commun', 'Disques', 'Installation', 'Etat', 'Jeu', 'MiseAJour', 'Pack4K', 'Titres', 'Cinematiques')),
)
# Tout autre fichier de launcher/ arrête la construction : une nouveauté s'ajoute ici après l'avoir regardée.
FACULTATIFS = re.compile(r'launcher/(images/[\w-]+\.(png|ico|jpg)|titres/(titres\.json|name[0-7]\.rgba\.gz)|cinematiques/[\w-]+\.(py|json|txt|toml|lock))', re.ASCII)
ECARTES = 'launcher/tests/'
PACK = 'launcher/cinematiques/pack.json'

# Ce que le moteur peut contenir en plus des classes : les fichiers de src/main/resources, de ces types.
# .glb et .parts.gz : les formes HD sculptées pour cette version, seulement dans leurs dossiers.
RESSOURCES = re.compile(r'[\w./-]+\.(png|json|css|fxml|lang|txt|tsv|csv|diff)|legend/game/npc/sculptures/[a-z0-9-]+/source\.glb|legend/game/tmd/rigid/[0-9a-f]{64}\.parts\.gz', re.ASCII)
# Chaque forme HD est regardée avant d'entrer dans cette liste, écrite par formes_hd.py : chemin et empreinte.
FORMES = 'tools/french/formes-hd.json'
DOSSIERS_FORMES = ('legend/game/npc/sculptures/', 'legend/game/tmd/rigid/')
GENERATEUR = 'LOD-HD-Player-FR modeles-hd'
FORME_MAX = 64 << 20
MOTEUR_OBLIGATOIRES = ('META-INF/MANIFEST.MF', 'legend/game/Main.class', 'legend/game/release/ReleaseRuntime.class', 'french/title_menu.png', 'french/disc-text.tsv')

SIGNATURES = {'.png': b'\x89PNG\r\n\x1a\n', '.jpg': b'\xff\xd8\xff', '.ico': b'\0\0\1\0', '.gz': b'\x1f\x8b', '.glb': b'glTF', '.class': b'\xca\xfe', '.jar': b'PK\3\4'}
CHEMIN = re.compile(r'(?<![\w.])/(?:home|Users)/\w|\b[A-Za-z]:[\\/]+Users[\\/]+\w', re.I)
IP = re.compile(r'(?<![\d.])\d{1,3}(?:\.\d{1,3}){3}(?![\d.])', re.ASCII)
RESEAUX = [ipaddress.ip_network(r) for r in ('10.0.0.0/8', '172.16.0.0/12', '192.168.0.0/16', '100.64.0.0/10', '169.254.0.0/16')]
HOTE = re.compile(r'\b[\w-]+\.ts\.net\b', re.I)
JETON = re.compile(r'(?<![A-Za-z0-9])(gh[pousr]_[A-Za-z0-9]{30,}|github_pat_\w{30,}|hf_[A-Za-z0-9]{30,}|sk-[\w-]{20,}|AKIA[A-Z0-9]{16}|AIza[\w-]{35}|xox[abprs]-[\w-]{10,})'
                   r'|-----BEGIN [A-Z ]*PRIVATE KEY-----', re.ASCII)
# Le compte et l'ordinateur qui construisent, sans avoir à écrire leur nom ici.
MOTS_PRIVES = tuple({m.lower() for m in (getpass.getuser(), Path.home().name, platform.node().split('.')[0]) if len(m) > 3 and m.lower() not in ('root', 'runner', 'user', 'localhost')})


class Refus(Exception):
    pass


def exiger(condition, texte):
    if not condition:
        raise Refus(texte)


def git(depot, *args):
    return subprocess.run(['git', '-C', str(depot), *args], check=True, capture_output=True).stdout


def fichiers(depot, *chemins):
    """Les fichiers enregistrés dans HEAD, avec les fins de ligne de .gitattributes, quels que soient l'ordinateur et ses réglages."""
    brut = git(depot, '-c', 'core.autocrlf=false', '-c', 'core.eol=lf', 'archive', '--format=tar', 'HEAD', '--', *chemins)
    resultat = {}
    with tarfile.open(fileobj=io.BytesIO(brut)) as tar:
        for membre in tar:
            if not membre.isdir():
                exiger(membre.isfile(), f'{membre.name} est un lien')
                resultat[membre.name] = tar.extractfile(membre).read()
    return resultat


def controler(nom, octets, binaire=False):
    """Le contenu correspond au type annoncé, et ne dit rien de l'ordinateur qui construit."""
    type_ = Path(nom).suffix
    if binaire:
        texte = octets.decode('latin-1')
    elif type_ in SIGNATURES:
        exiger(octets.startswith(SIGNATURES[type_]), f'{nom} n\'est pas un vrai fichier {type_}')
        texte = octets.decode('latin-1')
    else:
        try:
            texte = octets.decode('utf-8')
        except UnicodeDecodeError:
            raise Refus(f'{nom} n\'est pas un texte UTF-8') from None
        exiger('\0' not in texte, f'{nom} n\'est pas un texte')
    if type_ == '.ps1' or nom.endswith('LISEZ-MOI.txt'):
        exiger(octets.startswith(BOM), f'{nom} : il manque la marque UTF-8 (BOM), les accents seraient abîmés')
    if type_ in ('.ps1', '.cmd') or nom.endswith('LISEZ-MOI.txt'):
        exiger(octets.count(b'\n') == octets.count(b'\r\n'), f'{nom} : les fins de ligne doivent être CRLF')
    if type_ == '.json':
        try:
            json.loads(texte)
        except ValueError as e:
            raise Refus(f'{nom} : JSON abîmé ({e})') from None

    for motif, quoi in ((CHEMIN, 'chemin personnel'), (HOTE, 'adresse privée'), (JETON, 'jeton ou clé secrète')):
        if trouve := motif.search(texte):
            raise Refus(f'{nom} : {quoi} trouvé, « {trouve[0][:12]}... »')
    for ip in IP.findall(texte):
        try:
            adresse = ipaddress.ip_address(ip)
        except ValueError:
            continue
        exiger(not any(adresse in r for r in RESEAUX), f'{nom} : adresse privée trouvée, « {ip} »')
    for mot in MOTS_PRIVES:
        exiger(not re.search(rf'(?<!\w){re.escape(mot)}(?!\w)', texte, re.I), f'{nom} contient le nom de cet ordinateur ou de son compte')


def controler_forme(nom, octets):
    """Une forme HD est dans notre format, faite par nos outils, et son contenu décompressé ne dit rien de l'ordinateur."""
    if nom.endswith('.glb'):
        longueur = int.from_bytes(octets[12:16], 'little')
        try:
            entete = json.loads(octets[20:20 + longueur])
        except ValueError:
            raise Refus(f'{nom} : modèle abîmé') from None
        exiger(octets[:4] == b'glTF' and int.from_bytes(octets[8:12], 'little') == len(octets) and entete.get('asset', {}).get('generator') == GENERATEUR,
               f'{nom} : ce modèle ne vient pas de nos outils')
    elif nom.endswith('.parts.gz'):
        flux = zlib.decompressobj(31)
        try:
            contenu = flux.decompress(octets, FORME_MAX)
        except zlib.error:
            raise Refus(f'{nom} : forme abîmée') from None
        exiger(flux.eof and not flux.unused_data, f'{nom} : forme abîmée, trop grande ou suivie d\'autre chose')
        exiger(contenu[:4] == b'LODP', f'{nom} : ce n\'est pas une forme')
        controler(nom + ' (décompressé)', contenu, binaire=True)


def controler_formes(depot, contenus):
    liste = json.loads(git(depot, 'show', f'HEAD:{FORMES}'))
    exiger(set(liste) == set(contenus), f'Formes HD et {FORMES} différents : {sorted(set(liste) ^ set(contenus))[:3]}')
    for nom, octets in contenus.items():
        exiger(hashlib.sha256(octets).hexdigest() == liste[nom], f'{nom} n\'est pas la forme notée dans {FORMES}')
        controler_forme(nom, octets)
    regles = DOSSIERS_FORMES[0] + 'rules.json'
    if contenus:
        exiger(regles in contenus, f'Il manque {regles}')
        utilises = {r['packageId'] for r in json.loads(contenus[regles])}
        exiger(utilises == {n.split('/')[-2] for n in contenus if n.startswith(DOSSIERS_FORMES[0]) and n != regles}, 'Un personnage sculpté n\'a pas de règle, ou une règle pas de personnage')


def lire_versions(octets, version):
    v = json.loads(octets)
    moteur = v['composants']['moteur']
    archive = f'LOD-FR-v{version}.zip'
    exiger(v['version'] == version == moteur['version'] and moteur['nom'] == archive,
           f'launcher/versions.json annonce {v["version"]} (moteur {moteur["version"]}, {moteur["nom"]}), pas {version}')
    for nom, c in v['composants'].items():
        if nom in ('moteur', 'pack4k'):  # l'un est ajouté ici, l'autre est contrôlé fichier par fichier avec pack4k.json
            continue
        exiger(str(c.get('url', '')).startswith('https://'), f'versions.json, {nom} : url')
        exiger(type(c.get('octets')) is int and c['octets'] > 0, f'versions.json, {nom} : octets')
        exiger(re.fullmatch('[0-9a-f]{64}', str(c.get('sha256', ''))), f'versions.json, {nom} : sha256')
    return v, archive


def controler_pack(octets):
    """Le pack de cinématiques est à côté de l'archive : le launcher n'en connaît que ces adresses et ces empreintes."""
    pack = json.loads(octets)
    for f in pack['fichiers']:
        url = str(f.get('url', ''))
        exiger(url.startswith('https://') and not (pack['publie'] and '.invalid/' in url), f'pack.json, {f["nom"]} : url')
        for champ in ('octets', 'octetsVideo'):
            exiger(type(f.get(champ)) is int and f[champ] > 0, f'pack.json, {f["nom"]} : {champ}')
        for champ in ('sha256', 'sha256Video'):
            exiger(re.fullmatch('[0-9a-f]{64}', str(f.get(champ, ''))), f'pack.json, {f["nom"]} : {champ}')


def lire_moteur(depot):
    chemin = depot / MOTEUR
    recette = f'Compile-le : gradlew clean jar -PbuildCommit={git(depot, "rev-parse", "HEAD").decode().strip()}'
    exiger(chemin.is_file(), f'Il manque {MOTEUR}. {recette}')
    suivis = git(depot, 'ls-files', '-z', '--', *SOURCES_MOTEUR).decode().split('\0')
    exiger(max((depot / n).stat().st_mtime_ns for n in suivis if n) <= chemin.stat().st_mtime_ns, f'Le moteur est plus vieux que ses sources. {recette}')
    octets = chemin.read_bytes()

    ressources = fichiers(depot, 'src/main/resources')
    java = set(git(depot, 'ls-files', '-z', '--', 'src/main/java').decode().split('\0'))
    with zipfile.ZipFile(io.BytesIO(octets)) as jar:
        noms = [n for n in jar.namelist() if not n.endswith('/')]
        exiger(len(noms) == len(set(noms)), 'Le moteur contient deux fois le même fichier')
        for nom in MOTEUR_OBLIGATOIRES:
            exiger(nom in noms, f'Le moteur est incomplet, il manque {nom}. {recette}')
        controler_formes(depot, {n: jar.read(n) for n in noms if n.startswith(DOSSIERS_FORMES)})
        for nom in noms:
            contenu = jar.read(nom)
            if nom.endswith('.class'):
                exiger(vient_des_sources(depot, java, nom), f'Le moteur contient une classe étrangère : {nom}')
            elif nom != 'META-INF/MANIFEST.MF':
                exiger(RESSOURCES.fullmatch(nom) and ressources.get('src/main/resources/' + nom) == contenu, f'Le moteur contient un fichier étranger ou différent des sources : {nom}')
            controler(f'moteur, {nom}', contenu)
        commit = re.search(r'^Implementation-Commit: ([0-9a-f]{40})\r?$', jar.read('META-INF/MANIFEST.MF').decode(), re.M)
    exiger(commit, f'Le moteur ne dit pas de quel commit il vient. {recette}')
    ecart = subprocess.run(['git', '-C', str(depot), 'diff', '--quiet', commit[1], 'HEAD', '--', *SOURCES_MOTEUR], capture_output=True).returncode
    exiger(ecart in (0, 1), f'Le moteur vient d\'un commit inconnu : {commit[1]}. {recette}')
    exiger(ecart == 0, f'Les sources du moteur ont changé depuis {commit[1]}. {recette}')
    return octets


def vient_des_sources(depot, java, nom):
    dossier, _, classe = nom[:-len('.class')].rpartition('/')
    classe = classe.split('$')[0]
    if f'src/main/java/{dossier}/{classe}.java' in java:
        return True
    # Une deuxième classe déclarée dans le fichier d'une autre, du même dossier.
    voisins = [n for n in java if n.rpartition('/')[0] == f'src/main/java/{dossier}']
    declaration = re.compile(rf'\b(class|record|enum|interface) {re.escape(classe)}\b')
    return any(declaration.search((depot / n).read_text(encoding='utf-8')) for n in voisins)


def place(nom, version):
    """Où va un fichier du dépôt dans le dossier de l'utilisateur."""
    if nom == CMD:
        return nom.rpartition('/')[2]
    return f'moteur/{version}/{nom}' if nom in LANGUES else nom


def construire(depot, version, sortie):
    exiger(re.fullmatch(r'\d+\.\d+\.\d+(-[a-z0-9.]+)?', version, re.ASCII), f'Numéro de version refusé : {version}')
    exiger(not sortie.exists() or not any(sortie.iterdir()), f'Le dossier de sortie n\'est pas vide : {sortie}')
    exiger(not git(depot, 'status', '--porcelain'), 'Le dépôt a des modifications non enregistrées')

    presents = set(git(depot, 'ls-tree', '-r', '-z', '--name-only', 'HEAD').decode().split('\0'))
    for nom in OBLIGATOIRES:
        exiger(nom in presents, f'Il manque un fichier : {nom}')
    livres = {n: o for n, o in fichiers(depot, 'launcher', *(n for n in OBLIGATOIRES if not n.startswith('launcher/'))).items() if not n.startswith(ECARTES)}
    for nom, octets in livres.items():
        exiger(nom in OBLIGATOIRES or FACULTATIFS.fullmatch(nom), f'Fichier non prévu dans l\'archive : {nom}')
        controler(nom, octets)
    versions, archive = lire_versions(livres['launcher/versions.json'], version)
    if PACK in livres:
        controler_pack(livres[PACK])

    contenu = {place(n, version): o for n, o in livres.items()}
    contenu[f'moteur/{version}/lod-fr.jar'] = lire_moteur(depot)
    # Ce que le launcher peut effacer dans son dossier : le reste est au joueur.
    liste = sorted([n.removeprefix('launcher/') for n in contenu if n.startswith('launcher/')] + ['fichiers.json'])
    contenu['launcher/fichiers.json'] = (json.dumps({'schema': 1, 'fichiers': liste}, ensure_ascii=False, indent=1) + '\n').encode()
    jour = date.fromisoformat(versions['date'])
    tampon = io.BytesIO()
    with zipfile.ZipFile(tampon, 'w') as z:
        for nom in sorted(contenu):
            info = zipfile.ZipInfo('LOD-FR/' + nom, (jour.year, jour.month, jour.day, 0, 0, 0))
            info.create_system = 0  # sinon l'archive change selon le système qui construit
            info.compress_type = zipfile.ZIP_STORED if nom.endswith('.jar') else zipfile.ZIP_DEFLATED
            z.writestr(info, contenu[nom], compresslevel=9)
    octets = tampon.getvalue()

    moteur = versions['composants']['moteur']
    moteur.update(url=f'{moteur["page"]}/download/v{version}/{archive}', octets=len(octets), sha256=hashlib.sha256(octets).hexdigest())
    publies = {archive: octets, 'versions.json': (json.dumps(versions, ensure_ascii=False, indent=2) + '\n').encode()}
    publies['SHA256SUMS.txt'] = ''.join(f'{hashlib.sha256(o).hexdigest()}  {n}\n' for n, o in publies.items()).encode()
    sortie.mkdir(parents=True, exist_ok=True)
    for nom, o in publies.items():
        (sortie / nom).write_bytes(o)
    return publies


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('version')
    parser.add_argument('sortie', type=Path)
    a = parser.parse_args()
    try:
        publies = construire(DEPOT, a.version, a.sortie)
    except Refus as e:
        sys.exit(f'Refusé. {e}')
    print(publies['SHA256SUMS.txt'].decode(), end='')
    print(f'Étiquette à créer : v{a.version} sur {git(DEPOT, "rev-parse", "HEAD").decode().strip()}')
