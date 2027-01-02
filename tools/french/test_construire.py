"""Tests de construire.py sur un petit dépôt inventé : python3 -m unittest discover -s tools/french"""
import gzip
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import construire

V = '1.2.3-beta'
BOM = b'\xef\xbb\xbf'
PNG = b'\x89PNG\r\n\x1a\n' + bytes(8)
FORME, CORPS = 'legend/game/tmd/rigid/' + 'a' * 64 + '.parts.gz', 'legend/game/npc/sculptures/un-garde/source.glb'
REGLES = 'legend/game/npc/sculptures/rules.json'
VERSIONS = {
    'schema': 1, 'version': V, 'date': '2026-12-30', 'nouveautes': ['Première é.'],
    'composants': {
        'moteur': {'version': V, 'nom': f'LOD-FR-v{V}.zip', 'page': 'https://github.com/x/y/releases'},
        'hd': {'version': '1', 'nom': 'hd.zip', 'url': 'https://exemple.test/hd.zip', 'octets': 5, 'sha256': 'a' * 64},
    },
}


class Depot(unittest.TestCase):
    def setUp(self):
        dossier = tempfile.TemporaryDirectory()
        self.addCleanup(dossier.cleanup)
        self.base = Path(dossier.name)
        self.depot = self.base / "l'essai é"
        self.sorties = 0
        mots = mock.patch.object(construire, 'MOTS_PRIVES', ('jeanmachin',))
        mots.start()
        self.addCleanup(mots.stop)
        env = mock.patch.dict(os.environ, {'GIT_CONFIG_GLOBAL': os.devnull, 'GIT_CONFIG_NOSYSTEM': '1', 'GIT_AUTHOR_NAME': 't',
                                           'GIT_AUTHOR_EMAIL': 't@t', 'GIT_COMMITTER_NAME': 't', 'GIT_COMMITTER_EMAIL': 't@t'})
        env.start()
        self.addCleanup(env.stop)

        self.depot.mkdir()
        self.git('init', '-q')
        self.ecrire('.gitignore', b'/build/\n')
        for nom in construire.OBLIGATOIRES:
            self.ecrire(nom, self.contenu(nom))
        self.ecrire('launcher/versions.json', json.dumps(VERSIONS).encode())
        self.ecrire('launcher/tests/Commun.Tests.ps1', b'pas livre /home/jeanmachin')
        self.ecrire('launcher/images/icone.png', PNG)
        self.ecrire('src/main/java/legend/game/Main.java', b'class Main {} record Autre() {}')
        self.ecrire('src/main/java/legend/game/release/ReleaseRuntime.java', b'class ReleaseRuntime {}')
        self.ecrire('src/main/resources/french/title_menu.png', PNG)
        self.ecrire('src/main/resources/french/disc-text.tsv', b'a\tb\t1\n')
        self.ecrire('build.gradle', b'// rien\n')
        self.ecrire(construire.FORMES, b'{}')
        self.commit()
        self.moteur()

    @staticmethod
    def contenu(nom):
        if nom.endswith('.ps1') or nom == 'LISEZ-MOI.txt':
            return BOM + 'é\r\n'.encode()
        return {'.cmd': b'@echo off\r\n', '.json': b'{}'}.get(Path(nom).suffix, 'é\n'.encode())

    def git(self, *args):
        return subprocess.run(['git', '-C', str(self.depot), *args], check=True, capture_output=True, text=True).stdout.strip()

    def ecrire(self, nom, octets):
        chemin = self.depot / nom
        chemin.parent.mkdir(parents=True, exist_ok=True)
        chemin.write_bytes(octets)

    def commit(self):
        self.git('add', '-A')
        self.git('commit', '-qm', 'x', '--allow-empty')

    def moteur(self, commit=None, ajouts=None, retirer=()):
        entrees = {'META-INF/MANIFEST.MF': f'Manifest-Version: 1.0\r\nImplementation-Commit: {commit or self.git("rev-parse", "HEAD")}\r\n\r\n'.encode(),
                   'legend/game/Main.class': b'\xca\xfe', 'legend/game/Main$1.class': b'\xca\xfe', 'legend/game/Autre.class': b'\xca\xfe',
                   'legend/game/release/ReleaseRuntime.class': b'\xca\xfe', 'french/title_menu.png': PNG, 'french/disc-text.tsv': b'a\tb\t1\n'}
        entrees.update(ajouts or {})
        chemin = self.depot / construire.MOTEUR
        chemin.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(chemin, 'w') as z:
            for nom, octets in entrees.items():
                if nom not in retirer:
                    z.writestr(nom, octets)

    def construire(self, version=V):
        self.sorties += 1
        sortie = self.base / f'sortie{self.sorties}'
        construire.construire(self.depot, version, sortie)
        return sortie

    def refuse(self, morceau, version=V):
        with self.assertRaises(construire.Refus) as contexte:
            self.construire(version)
        self.assertIn(morceau, str(contexte.exception))
        self.assertFalse((self.base / f'sortie{self.sorties}').exists(), 'rien ne doit être écrit après un refus')

    def livrer(self, nom, octets):
        """Enregistre un fichier, avec un moteur à jour."""
        self.ecrire(nom, octets)
        self.commit()
        self.moteur()


class Archive(Depot):
    def test_contenu_exact(self):
        with zipfile.ZipFile(self.construire() / f'LOD-FR-v{V}.zip') as z:
            attendu = {'LOD-FR/' + construire.place(n, V) for n in construire.OBLIGATOIRES}
            attendu |= {'LOD-FR/launcher/images/icone.png', 'LOD-FR/launcher/fichiers.json', f'LOD-FR/moteur/{V}/lod-fr.jar'}
            self.assertEqual(attendu, set(z.namelist()))
            # Le launcher n'efface de son dossier que ce qui est dans cette liste.
            liste = json.loads(z.read('LOD-FR/launcher/fichiers.json'))
            self.assertEqual(liste, {'schema': 1, 'fichiers': sorted(n.removeprefix('LOD-FR/launcher/') for n in attendu if n.startswith('LOD-FR/launcher/'))})
            self.assertIn(f'LOD-FR/moteur/{V}/lang/core.fr.lang', attendu)
            self.assertIn('LOD-FR/Legend of Dragoon FR.cmd', attendu)
            self.assertEqual(z.read(f'LOD-FR/moteur/{V}/lod-fr.jar'), (self.depot / construire.MOTEUR).read_bytes())
            self.assertEqual(z.read('LOD-FR/launcher/Tache.ps1'), BOM + 'é\r\n'.encode())

    def test_versions_et_sommes(self):
        sortie = self.construire()
        self.assertEqual({f'LOD-FR-v{V}.zip', 'versions.json', 'SHA256SUMS.txt'}, {p.name for p in sortie.iterdir()})
        archive = (sortie / f'LOD-FR-v{V}.zip').read_bytes()
        publie = json.loads((sortie / 'versions.json').read_text(encoding='utf-8'))
        moteur = publie['composants'].pop('moteur')
        self.assertEqual(moteur, {**VERSIONS['composants']['moteur'], 'octets': len(archive), 'sha256': hashlib.sha256(archive).hexdigest(),
                                  'url': f'https://github.com/x/y/releases/download/v{V}/LOD-FR-v{V}.zip'})
        self.assertEqual(publie, {**VERSIONS, 'composants': {'hd': VERSIONS['composants']['hd']}})
        sommes = ''.join(f'{hashlib.sha256((sortie / n).read_bytes()).hexdigest()}  {n}\n' for n in (f'LOD-FR-v{V}.zip', 'versions.json'))
        self.assertEqual(sommes, (sortie / 'SHA256SUMS.txt').read_text())

    def test_deux_constructions_identiques(self):
        premiere = self.construire()
        for chemin in self.depot.rglob('*.ps1'):
            os.utime(chemin, (1, 1))
        copie = self.base / 'copie'
        shutil.copytree(self.depot, copie)
        self.depot = copie
        seconde = self.construire()
        for nom in (f'LOD-FR-v{V}.zip', 'versions.json', 'SHA256SUMS.txt'):
            self.assertEqual((premiere / nom).read_bytes(), (seconde / nom).read_bytes(), nom)
        with zipfile.ZipFile(seconde / f'LOD-FR-v{V}.zip') as z:
            self.assertEqual({(2026, 12, 30, 0, 0, 0)}, {i.date_time for i in z.infolist()})
            self.assertEqual(sorted(z.namelist()), z.namelist())


class Depart(Depot):
    def test_modification_non_enregistree(self):
        self.ecrire('launcher/Tache.ps1', BOM + b'autre\r\n')
        self.refuse('non enregistrées')

    def test_fichier_nouveau_non_enregistre(self):
        self.ecrire('brouillon.txt', b'x')
        self.refuse('non enregistrées')

    def test_version(self):
        self.refuse('versions.json', '1.2.4')
        self.refuse('Numéro de version', '1.2.3/../x')

    def test_version_du_moteur(self):
        for champ, valeur in (('version', '9'), ('nom', 'autre.zip')):
            v = json.loads(json.dumps(VERSIONS))
            v['composants']['moteur'][champ] = valeur
            self.livrer('launcher/versions.json', json.dumps(v).encode())
            self.refuse('versions.json')

    def test_composant_sans_empreinte(self):
        for champ, valeur in (('sha256', 'A' * 64), ('sha256', 'a' * 63), ('octets', 0), ('url', 'http://exemple.test/hd.zip')):
            v = json.loads(json.dumps(VERSIONS))
            v['composants']['hd'][champ] = valeur
            self.livrer('launcher/versions.json', json.dumps(v).encode())
            self.refuse(f'hd : {champ}')

    def test_pack_de_cinematiques(self):
        nom = 'launcher/cinematiques/pack.json'
        fichier = {'nom': 'UNH', 'url': 'https://exemple.invalid/UNH.lodv', 'octets': 32, 'sha256': 'a' * 64, 'octetsVideo': 9, 'sha256Video': 'b' * 64, 'images': 3}
        pack = {'schema': 1, 'version': '1', 'publie': False, 'page': 'https://exemple.invalid', 'fichiers': [fichier]}
        self.livrer(nom, json.dumps(pack).encode())
        with zipfile.ZipFile(self.construire() / f'LOD-FR-v{V}.zip') as z:
            self.assertIn('LOD-FR/' + nom, z.namelist())
        # Annoncé comme publié, il doit avoir une vraie adresse.
        self.livrer(nom, json.dumps({**pack, 'publie': True}).encode())
        self.refuse('UNH : url')
        fichier['url'] = 'https://exemple.test/UNH.lodv'
        self.livrer(nom, json.dumps({**pack, 'publie': True}).encode())
        self.construire()
        for champ, valeur in (('url', 'http://127.0.0.1:8000/UNH.lodv'), ('octets', 0), ('octetsVideo', '9'), ('sha256', 'A' * 64), ('sha256Video', '')):
            self.livrer(nom, json.dumps({**pack, 'fichiers': [{**fichier, champ: valeur}]}).encode())
            self.refuse(f'UNH : {champ}')

    def test_sortie_deja_remplie(self):
        sortie = self.construire()
        with self.assertRaises(construire.Refus):
            construire.construire(self.depot, V, sortie)


class Moteur(Depot):
    def test_manque(self):
        (self.depot / construire.MOTEUR).unlink()
        self.refuse('Compile')

    def test_plus_vieux_que_les_sources(self):
        jar = self.depot / construire.MOTEUR
        source = 2 * 10**18
        os.utime(self.depot / 'build.gradle', ns=(1, source))
        os.utime(jar, ns=(1, source - 1))
        self.refuse('plus vieux')
        os.utime(jar, ns=(1, source))
        self.construire()

    def test_sources_changees_depuis(self):
        ancien = self.git('rev-parse', 'HEAD')
        self.ecrire('src/main/java/legend/game/Main.java', b'class Main { int x; } record Autre() {}')
        self.commit()
        self.moteur(ancien)
        self.refuse('ont changé')

    def test_autre_changement_accepte(self):
        ancien = self.git('rev-parse', 'HEAD')
        self.ecrire('README.md', b'x')
        self.commit()
        self.moteur(ancien)
        self.construire()

    def test_commit_absent_ou_inconnu(self):
        for commit in ('unrecorded', 'f' * 40, '--output=x'):
            self.moteur(commit)
            self.refuse('commit')

    def test_contenu_interdit(self):
        for nom, octets in (('org/tiers/Truc.class', b'\xca\xfe'), ('legend/game/Inconnu.class', b'\xca\xfe'), ('french/title_menu.png', PNG + b'x'),
                            ('french/video.mp4', b'x'), ('lib/autre.jar', b'PK'), ('META-INF/services/x', b'x'), ('legend/tiers/Main.class', b'\xca\xfe')):
            with self.subTest(nom):
                self.moteur(ajouts={nom: octets})
                self.refuse(nom)

    def test_type_interdit_meme_dans_les_sources(self):
        self.livrer('src/main/resources/french/video.mp4', b'x')
        self.moteur(ajouts={'french/video.mp4': b'x'})
        self.refuse('french/video.mp4')

    def formes(self, **contenus):
        """Un dépôt avec des formes HD, notées dans la liste. Rend ce que le moteur contient en plus."""
        entete = json.dumps({'asset': {'version': '2.0', 'generator': construire.GENERATEUR}}).encode()
        corps = b'glTF' + (2).to_bytes(4, 'little') + (20 + len(entete)).to_bytes(4, 'little') + len(entete).to_bytes(4, 'little') + b'JSON' + entete
        formes = {CORPS: corps, FORME: gzip.compress(b'LODP' + bytes(9)), REGLES: json.dumps([{'packageId': 'un-garde'}]).encode(), **contenus}
        formes = {n: o for n, o in formes.items() if o is not None}
        for nom, octets in formes.items():
            self.ecrire('src/main/resources/' + nom, octets)
        self.ecrire(construire.FORMES, json.dumps({n: hashlib.sha256(o).hexdigest() for n, o in formes.items()}).encode())
        self.commit()
        self.moteur(ajouts=formes)
        return formes

    def test_formes_hd(self):
        self.formes()
        self.construire()

    def test_forme_pas_notee_ou_changee(self):
        formes = self.formes()
        intrus = 'legend/game/npc/sculptures/essai/source.glb'
        self.livrer('src/main/resources/' + intrus, formes[CORPS])
        self.moteur(ajouts={**formes, intrus: formes[CORPS]})
        self.refuse(intrus)
        self.git('rm', '-q', 'src/main/resources/' + intrus)
        autre = gzip.compress(b'LODP' + bytes(12))
        self.livrer('src/main/resources/' + FORME, autre)
        self.moteur(ajouts={**formes, FORME: autre})
        self.refuse('pas la forme notée')

    def test_forme_etrangere_ou_abimee(self):
        entete = b'{"asset":{"generator":"Tripo"}}'
        tiers = b'glTF' + (2).to_bytes(4, 'little') + (20 + len(entete)).to_bytes(4, 'little') + len(entete).to_bytes(4, 'little') + b'JSON' + entete
        for nom, octets, morceau in ((CORPS, tiers, 'nos outils'), (CORPS, b'glTF' + bytes(30), 'abîmé'), (FORME, gzip.compress(b'autre'), 'pas une forme'),
                                     (FORME, gzip.compress(b'LODP')[:-3], 'abîmée'), (FORME, gzip.compress(b'LODP') + b'suite', "suivie d'autre chose"),
                                     (FORME, gzip.compress(b'LODP /home/quelquun/essai '), 'chemin personnel')):
            with self.subTest(morceau):
                self.formes(**{nom: octets})
                self.refuse(morceau)
        with mock.patch.object(construire, 'FORME_MAX', 100):
            self.formes(**{FORME: gzip.compress(b'LODP' + bytes(1000))})
            self.refuse('trop grande')

    def test_regles_des_personnages(self):
        self.formes(**{REGLES: b'[]'})
        self.refuse('pas de règle')
        self.git('rm', '-q', 'src/main/resources/' + REGLES)
        self.formes(**{REGLES: None})
        self.refuse('Il manque')

    def test_forme_hors_de_son_dossier(self):
        for nom, octets in (('french/modele.glb', b'glTF'), ('french/x.parts.gz', b'\x1f\x8b')):
            with self.subTest(nom):
                self.livrer('src/main/resources/' + nom, octets)
                self.moteur(ajouts={nom: octets})
                self.refuse(nom)
                self.git('rm', '-q', 'src/main/resources/' + nom)

    def test_fichier_en_double(self):
        with self.assertWarns(UserWarning), zipfile.ZipFile(self.depot / construire.MOTEUR, 'a') as z:
            z.writestr('legend/game/Main.class', b'\xca\xfe')
        self.refuse('deux fois')

    def test_incomplet(self):
        self.moteur(retirer=('french/disc-text.tsv',))
        self.refuse('french/disc-text.tsv')

    def test_chemin_personnel_dans_une_classe(self):
        self.moteur(ajouts={'legend/game/Main.class': b'\xca\xfe\x00\x10/home/quelquun/x\x00'})
        self.refuse('chemin personnel')


class ListeBlanche(Depot):
    def test_fichier_non_prevu(self):
        for nom in ('launcher/autre.ps1', 'launcher/noyau/Autre.ps1', 'launcher/images/video.mp4', 'launcher/images/sous/x.png', 'launcher/mod.jar',
                    'launcher/cinematiques/modele.safetensors'):
            with self.subTest(nom):
                self.livrer(nom, BOM + b'x\r\n')
                self.refuse(f"non prévu dans l'archive : {nom}")
                self.git('rm', '-q', nom)

    def test_fichier_obligatoire_absent(self):
        for nom in ('launcher/Fenetre.ps1', 'LICENSE', 'lang/core.fr.lang'):
            with self.subTest(nom):
                self.git('rm', '-q', nom)
                self.commit()
                self.moteur()
                self.refuse(nom)
                self.livrer(nom, self.contenu(nom))

    def test_lien(self):
        (self.depot / 'launcher/images/lien.png').symlink_to('icone.png')
        self.commit()
        self.moteur()
        self.refuse('lien')

    def test_faux_type(self):
        for nom, octets in (('launcher/images/icone.png', b'\0' * 12 + b'ftypisom'), ('CREDITS', b'\0\xff' * 9), ('launcher/pack4k.json', b'{'),
                            ('launcher/Tache.ps1', b'sans marque\r\n'), ('launcher/Tache.ps1', BOM + b'a\nb\r\n'), ('LISEZ-MOI.txt', b'x\r\n')):
            with self.subTest(nom):
                self.livrer(nom, octets)
                self.refuse(nom)
                self.livrer(nom, PNG if nom.endswith('.png') else self.contenu(nom))


class Secrets(Depot):
    def cas(self, texte, morceau):
        with self.subTest(texte):
            self.livrer('CREDITS', texte.encode())
            self.refuse(morceau)

    def test_refuses(self):
        for texte in ('/home/quelquun/jeu', '/Users/quelquun/jeu', r'C:\Users\quelquun\jeu', r'D:\\Users\\quelquun', 'C:/Users/quelquun'):
            self.cas(texte, 'chemin personnel')
        for texte in ('http://10.0.0.4/', '192.168.1.20', '172.16.0.1', '172.31.255.1', '100.64.0.1:80', '100.127.3.4', 'machine.reseau.ts.net'):
            self.cas(texte, 'adresse privée')
        for texte in ('ghp_' + 'a' * 36, 'github_pat_' + 'a' * 40, 'hf_' + 'a' * 34, 'sk-' + 'a' * 40, 'AKIA' + 'A' * 16, 'AIza' + 'a' * 35, '-----BEGIN RSA ' + 'PRIVATE KEY-----'):
            self.cas(texte, 'jeton')
        self.cas('fait par JeanMachin', 'nom de cet ordinateur')

    def test_acceptes(self):
        for texte in ('127.0.0.1', '172.32.0.1', '100.128.0.1', '10.0.19041.1', '25.0.5.1', r'%USERPROFILE%\Bureau', '/home/', 'jeanmachins', 'disk-' + 'a' * 40):
            with self.subTest(texte):
                self.livrer('CREDITS', texte.encode())
                self.construire()


if __name__ == '__main__':
    unittest.main()
