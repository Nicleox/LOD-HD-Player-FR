import hashlib
import io
import json
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import catalogue_4k as k


def jar(entrees, methode=zipfile.ZIP_STORED):
    f = io.BytesIO()
    with zipfile.ZipFile(f, 'w', methode) as z:
        for nom, octets in entrees.items():
            z.writestr(nom, octets)
    return f.getvalue()


ENTREES = {'A.class': b'code', 't/name0.rgba': b'anglais!', 'fin.txt': b'z'}
TITRES = {'t/name0.rgba': b'francais'}


class ModuleFrancaisTest(unittest.TestCase):
    def test_seul_le_titre_change(self):
        with zipfile.ZipFile(io.BytesIO(k.module_francais(jar(ENTREES), TITRES))) as z:
            self.assertIsNone(z.testzip())
            self.assertEqual({n: z.read(n) for n in z.namelist()}, ENTREES | TITRES)

    def test_refuse_ce_qui_ne_se_remplace_pas_sur_place(self):
        for origine, titres in ((jar(ENTREES, zipfile.ZIP_DEFLATED), TITRES), (jar(ENTREES), {'t/name0.rgba': b'trop long pour la place'})):
            self.assertRaises(SystemExit, k.module_francais, origine, titres)


class CatalogueTest(unittest.TestCase):
    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        self.pack = Path(d.name)
        boites = {'warp_fx': 'world_map', 'water_fx': 'field_effects', 'ray_fx': 'battle_spells', 'boss_fx': 'battle_boss', 'iki_cinema': 'battle_screen'}
        ids = [*boites, 'disc1_scenery', 'later_scenery', 'seraphim_arenas', 'hd_markers', 'save_point_fx', 'screen_fx', 'transition_fx', 'addition_fx', 'title_background_4k', 'hd_menus', 'hd_dialogue', 'battle_hud_hd', 'battle_text', 'legacy_ui']
        self.approuves = []
        for i, nom in k.PERSONNAGES.items():
            self.pose('mods/' + nom, jar(ENTREES | {'id': i.encode()}))
        for i in ids:
            self.pose(f'mods/{i}.jar', octets := jar(ENTREES | {'id': i.encode()}))
            m = {'id': i, 'sha256': hashlib.sha256(octets).hexdigest(), 'category': 'background' if 'scenery' in i else 'autre'}
            if i in boites:
                m['box'] = boites[i]
            if i == 'seraphim_arenas':
                m['folder'] = {'leaf': 'ArenaHD'}
            self.approuves.append(m)
        for nom in ('Disc1-4K/1.zip', 'Discs2-4-4K/2.zip', 'ArenaHD/Sky/3.png', 'Lisez.txt', 'mods/Inconnu.jar'):
            self.pose(nom, nom.encode())

    def pose(self, nom, octets):
        (self.pack / nom).parent.mkdir(parents=True, exist_ok=True)
        (self.pack / nom).write_bytes(octets)

    def test_seulement_les_groupes_proposes(self):
        c = k.catalogue(self.pack, self.approuves, '1816', TITRES)
        chemins = {f['chemin'] for f in c['fichiers']}
        self.assertTrue({'Disc1-4K/1.zip', 'Discs2-4-4K/2.zip', 'ArenaHD/Sky/3.png', 'mods/warp_fx.jar', 'mods/hd_menus.jar', 'mods/battle_text.jar', 'mods/BattleActors-v01.jar'} <= chemins)
        self.assertEqual(c['modules']['later_npcs'], 'mods/Discs2-4NPCs-v01.jar')
        self.assertFalse(chemins & {'mods/iki_cinema.jar', 'mods/legacy_ui.jar', 'mods/Inconnu.jar', 'Lisez.txt'})
        self.assertEqual({t['dossier']: t['entier'] for t in c['options']['textures']}, {'Disc1-4K': False, 'Discs2-4-4K': False, 'ArenaHD': True})
        self.assertEqual(json.loads(k.texte(c)), c)
        self.assertEqual(sum(g['octets'] for g in c['groupes']), sum(f['octets'] for f in c['fichiers']))

    def test_textures_de_personnages_absentes_refuse(self):
        (self.pack / 'mods/BattleActors-v01.jar').unlink()
        self.assertRaises(SystemExit, k.catalogue, self.pack, self.approuves, '1816', TITRES)

    def test_module_change_refuse(self):
        self.pose('mods/water_fx.jar', b'autre chose')
        self.assertRaises(SystemExit, k.catalogue, self.pack, self.approuves, '1816', TITRES)


class LivreTest(unittest.TestCase):
    def test_catalogue_livre(self):
        c = json.loads((k.LANCEUR / 'pack4k.json').read_text(encoding='utf-8'))
        approuves = {m['id']: m for m in json.loads((k.RACINE / 'tools/release/scenery-seed.json').read_text(encoding='utf-8-sig'))['modules']}
        fichiers = {f['chemin']: f for f in c['fichiers']}
        self.assertEqual({g['id']: g['modules'] for g in c['groupes']}, k.groupes(approuves.values()))
        for i, chemin in c['modules'].items():
            if i in k.PERSONNAGES:
                self.assertEqual(chemin, 'mods/' + k.PERSONNAGES[i])
            else:
                self.assertEqual(fichiers[chemin]['sha256'], approuves[i]['sha256'], i)
        for ligne in approuves['seraphim_arenas']['folder']['list']:
            nom, octets, sha = ligne.split('|')
            f = fichiers['ArenaHD/' + nom]
            self.assertEqual((f['octets'], f['sha256']), (int(octets), sha), nom)

    def test_titres_livres(self):
        liste = json.loads((k.LANCEUR / 'titres/titres.json').read_text(encoding='utf-8'))['titres']
        octets = k.titres_francais()
        self.assertEqual([t['entree'] for t in liste], [f'seraphim/warp/name{i}.rgba' for i in range(8)])
        for t in liste:
            o = octets[t['entree']]
            self.assertEqual((len(o), o[:4], hashlib.sha256(o).hexdigest()), (4 + 1024 * 192 * 4, b'\x04\0\0\xc0', t['sha256']), t['texte'])
            # Un vrai dessin : du transparent, du plein, et rien sur les bords.
            alpha = o[7::4]
            self.assertEqual((min(alpha), max(alpha), max(alpha[:1024]), max(alpha[-1024:])), (0, 255, 0, 0), t['texte'])


if __name__ == '__main__':
    unittest.main()
