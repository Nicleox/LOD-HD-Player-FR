import json
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import surveiller as s

VERSIONS = {
    'composants': {
        'hd': {'version': '0.3.2-beta', 'page': 'https://exemple.invalid/hd'},
        'severed': {'version': '3.0.0', 'page': 'https://exemple.invalid/severed'},
        'java': {'version': '25.0.5.1+2', 'nom': 'OpenJDK25U-jre_x64_windows_hotspot_25.0.5.1_2.zip', 'page': 'https://exemple.invalid/java'},
        'pack4k': {'nom': 'Pack 1816.zip', 'url': 'https://drive.invalid/f', 'octets': 500, 'modifie': '2026-12-20T07:46:42Z', 'page': 'https://exemple.invalid/pack'},
    },
    'surveillance': {'hd': 'https://exemple.invalid/latest.json'},
}


class Reseau:
    """Des réponses enregistrées, et un dépôt GitHub en mémoire."""

    def __init__(self, hd='0.3.2-beta', severed='release-3.0.0', date='Sun, 20 Dec 2026 07:46:42 GMT', octets=500, java='jdk-25.0.5.1+2'):
        self.reponses = {
            VERSIONS['surveillance']['hd']: (200, {}, json.dumps({'version': hd, 'bytes': 9, 'sha256': 'a' * 64}).encode()),
            s.SEVERED: (200, {}, json.dumps({'tag_name': severed, 'published_at': '2026-12-01T00:00:00Z'}).encode()),
            s.JAVA.format(25): (200, {}, json.dumps([{'release_name': java, 'binary': {'package': {'size': 7, 'checksum': 'b' * 64}}}]).encode()),
            VERSIONS['composants']['pack4k']['url']: (206, {'content-range': f'bytes 0-0/{octets}', 'content-disposition': 'attachment; filename="Pack 1816.zip"', 'last-modified': date}, b'P'),
        }
        self.tickets, self.ecritures, self.jetons = [], [], []

    def ticket(self, corps, etat='open', auteur=s.AUTEUR, **plus):
        self.tickets.append({'number': len(self.tickets) + 1, 'state': etat, 'body': corps, 'user': {'login': auteur}, **plus})

    def __call__(self, url, entetes=None, corps=None, methode=None):
        if 'Authorization' in (entetes or {}):
            self.jetons.append(url)
        if '/repos/moi/jeu/issues' in url:
            if methode == 'POST':
                self.ticket(corps['body'])
            elif methode == 'PATCH':
                self.tickets[int(url.rsplit('/', 1)[1]) - 1]['body'] = corps['body']
            else:
                page = int(url.rsplit('page=', 1)[1])
                return 200, {}, json.dumps(self.tickets[(page - 1) * 100:page * 100]).encode()
            self.ecritures.append((methode, url))
            return 200, {}, b'{}'
        reponse = self.reponses[url]
        if isinstance(reponse, Exception):
            raise reponse
        return reponse


class SurveillerTest(unittest.TestCase):
    def lancer(self, reseau, *arguments, jeton='jeton'):
        with tempfile.TemporaryDirectory() as d:
            f = Path(d) / 'versions.json'
            f.write_text(json.dumps(VERSIONS), encoding='utf-8')
            self.sortie = []
            with mock.patch.dict(os.environ, {'GITHUB_TOKEN': jeton, 'GITHUB_REPOSITORY': ''}):
                return s.principal(['--versions', str(f), *(arguments or ('--depot', 'moi/jeu'))], reseau, self.sortie.append)

    def test_rien_de_nouveau(self):
        r = Reseau()
        self.assertEqual(self.lancer(r), 0)
        self.assertEqual((r.ecritures, self.sortie), ([], ['Rien de nouveau.']))

    def test_un_ticket_par_nouveaute_et_jamais_deux(self):
        r = Reseau('0.3.3-beta', 'release-3.1.0', 'Fri, 01 Jan 2027 10:00:00 GMT', 600, 'jdk-25.0.6+4')
        self.lancer(r)
        self.assertEqual([m for m, _ in r.ecritures], ['POST'] * 4)
        self.lancer(r)
        self.assertEqual(len(r.ecritures), 4)
        # Fermé à la main : on n'insiste pas. Une version suivante, elle, a son ticket.
        r.tickets[0]['state'] = 'closed'
        self.lancer(r)
        self.assertEqual(len(r.ecritures), 4)
        r.reponses.update(Reseau('0.3.4-beta').reponses)
        self.lancer(r)
        self.assertEqual(len(r.tickets), 5)

    def test_java(self):
        # Une correction de Java change parfois seulement le nombre après le +.
        for publie, attendu in (('jdk-25.0.5.1+2', 0), ('jdk-25.0.5+9', 0), ('jdk-25.0.5.1+3', 1), ('jdk-25.0.6+1', 1)):
            r = Reseau(java=publie)
            self.assertEqual(self.lancer(r), 0)
            self.assertEqual(len(r.tickets), attendu, publie)
        self.assertIn('Version publiée : 25.0.6+1', r.tickets[0]['body'])
        r = Reseau()
        r.reponses[s.JAVA.format(25)] = (200, {}, b'[]')
        self.assertEqual(self.lancer(r), 0)
        self.assertTrue(self.sortie[0].startswith('Illisible : Java'))

    def test_complete_le_ticket_ouvert(self):
        r = Reseau('0.3.3-beta')
        r.ticket('<!-- surveillance-amont: hd 0.3.3-beta -->\nancien texte')
        self.lancer(r)
        self.assertEqual([m for m, _ in r.ecritures], ['PATCH'])
        self.assertIn('Taille : 9 octets', r.tickets[0]['body'])
        r.tickets[0]['body'] = r.tickets[0]['body'].replace('\n', '\r\n')
        self.lancer(r)
        self.assertEqual(len(r.ecritures), 1)

    def test_ticket_d_une_autre_personne_ignore(self):
        r = Reseau('0.3.3-beta')
        r.ticket('<!-- surveillance-amont: hd 0.3.3-beta -->', auteur='quelquun')
        r.ticket('<!-- surveillance-amont: hd 0.3.3-beta -->', pull_request={})
        self.lancer(r)
        self.assertEqual([m for m, _ in r.ecritures], ['POST'])

    def test_trouve_un_ticket_au_dela_de_la_premiere_page(self):
        r = Reseau('0.3.3-beta')
        for _ in range(130):
            r.ticket('autre')
        r.ticket('<!-- surveillance-amont: hd 0.3.3-beta -->', 'closed')
        self.lancer(r)
        self.assertEqual(r.ecritures, [])

    def test_a_blanc_n_ecrit_rien_et_se_passe_de_jeton(self):
        r = Reseau('0.3.3-beta')
        self.assertEqual(self.lancer(r, '--a-blanc', jeton=''), 0)
        self.assertEqual((r.ecritures, r.jetons), ([], []))
        self.assertIn('LOD HD Player 0.3.3-beta', self.sortie[0])
        self.assertEqual(self.lancer(r, '--depot', 'moi/jeu', jeton=''), 2)

    def test_le_jeton_ne_va_qu_a_github(self):
        r = Reseau('0.3.3-beta')
        self.lancer(r)
        self.assertTrue(r.jetons and all(u.startswith(s.API + '/repos/moi/jeu/') for u in r.jetons))

    def test_une_panne_ne_cache_pas_le_reste(self):
        r = Reseau('0.3.3-beta')
        r.reponses[VERSIONS['composants']['pack4k']['url']] = (200, {'content-type': 'text/html'}, b'<html>')
        r.reponses[s.SEVERED] = OSError('coupé')
        self.assertEqual(self.lancer(r), 0)
        self.assertEqual(len(r.ecritures), 1)
        self.assertEqual(sum(l.startswith('Illisible') for l in self.sortie), 2)
        r.reponses[VERSIONS['surveillance']['hd']] = (200, {}, b'pas du json')
        self.assertEqual(self.lancer(r), 0)
        r.reponses[s.JAVA.format(25)] = OSError('coupé')
        self.assertEqual(self.lancer(r), 1)

    def test_texte_venu_d_ailleurs_neutralise(self):
        r = Reseau()
        url = VERSIONS['composants']['pack4k']['url']
        r.reponses[url] = (206, {**r.reponses[url][1], 'content-disposition': 'attachment; filename="@tous <!-- x --> [a](b)`.zip"'}, b'P')
        self.lancer(r)
        ligne = next(l for l in r.tickets[0]['body'].split('\n') if l.startswith('- Fichier en ligne'))
        self.assertFalse(set(ligne) & set('@<>[]`!'))

    def test_ordre_des_versions(self):
        ordre = ['0.3.1', '0.3.2-alpha', '0.3.2-beta', '0.3.2-beta.2', '0.3.2-beta.10', '0.3.2', '0.10.0', 'v1.0.0']
        self.assertEqual(sorted(ordre, key=s.cle_version), ordre)
        self.assertEqual(s.cle_version('1.0'), s.cle_version('v1.0.0'))
        for faux in ('', 'main', '../1'):
            self.assertRaises(s.Illisible, s.cle_version, faux)

    def test_versions_livrees(self):
        v = json.loads(s.VERSIONS.read_text(encoding='utf-8'))
        self.assertTrue(v['surveillance']['hd'].startswith('https://'))
        for cle in ('nom', 'url', 'octets', 'modifie', 'page'):
            self.assertIn(cle, v['composants']['pack4k'])


if __name__ == '__main__':
    unittest.main()
