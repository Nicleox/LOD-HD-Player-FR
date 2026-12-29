"""La liste livrée des outils de cinématiques est cohérente. Sans réseau."""
import json
import re
import unittest
from pathlib import Path

import verrouiller

CINEMATIQUES = Path(__file__).resolve().parents[2] / 'launcher' / 'cinematiques'


class Verrou(unittest.TestCase):
    def test_choisit_la_roue_de_windows(self):
        noms = ['a-1-cp313-cp313-win_amd64.whl', 'a-1-cp312-cp312-win_arm64.whl', 'a-1-cp312-cp312-manylinux_2_28_x86_64.whl', 'a-1-py3-none-any.whl', 'a-1-cp39-abi3-win_amd64.whl', 'a-1-cp312-cp312-win_amd64.whl']
        self.assertEqual([verrouiller.rang(n) for n in noms], [None, None, None, 3, 1, 0])
        self.assertIsNone(verrouiller.rang('a-1-cp313-abi3-win_amd64.whl'))

    def test_chaque_dependance_a_son_fichier_et_son_empreinte(self):
        outils = json.loads((CINEMATIQUES / 'outils.json').read_text(encoding='utf-8'))
        lignes = [l for l in (CINEMATIQUES / 'dependances.txt').read_text(encoding='utf-8').splitlines() if l[0] != '#']
        for ligne in lignes:
            self.assertRegex(ligne, r'^[a-z0-9-]+==\S+ --hash=sha256:[0-9a-f]{64}$')
        self.assertEqual(sorted(l[-64:] for l in lignes), sorted(p['sha256'] for p in outils['paquets']))

        fichiers = [outils['uv'], outils['python'], outils['seedvr2'], *outils['modeles'], *outils['paquets']]
        self.assertEqual(len({f['nom'] for f in fichiers}), len(fichiers))
        for f in fichiers:
            self.assertTrue(f['url'].startswith('https://'), f['nom'])
            self.assertTrue(re.fullmatch('[0-9a-f]{64}', f['sha256']) and f['octets'] > 0, f['nom'])
            self.assertFalse('/main/' in f['url'] or '/latest/' in f['url'], 'adresse qui peut changer : ' + f['url'])

    def test_l_archive_n_accepte_que_ces_fichiers(self):
        for f in CINEMATIQUES.iterdir():
            if f.name != '__pycache__':
                self.assertTrue(f.is_file() and f.suffix in ('.py', '.json', '.txt', '.toml', '.lock'), f.name)


if __name__ == '__main__':
    unittest.main()
