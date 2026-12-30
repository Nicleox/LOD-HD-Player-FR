"""Regarde si les projets dont dépend LOD-FR ont publié du nouveau, et ouvre un ticket par nouveauté.

Compare launcher/versions.json avec la dernière version de LOD HD Player, celle de Severed Chains, celle de Java et le fichier du pack 4K sur Google Drive.
Une nouveauté déjà signalée n'ouvre jamais un second ticket, même si le premier est fermé. Un ticket ouvert dont le contenu change est complété.

    python surveiller.py --a-blanc                      montre ce qui serait fait, n'écrit rien
    GITHUB_TOKEN=... python surveiller.py --depot compte/depot
"""
import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request
from email.utils import parsedate_to_datetime
from pathlib import Path

VERSIONS = Path(__file__).resolve().parents[2] / 'launcher/versions.json'
API = 'https://api.github.com'
SEVERED = f'{API}/repos/Legend-of-Dragoon-Modding/Severed-Chains/releases/latest'
JAVA = 'https://api.adoptium.net/v3/assets/latest/{}/hotspot?architecture=x64&image_type=jre&os=windows'
AUTEUR = 'github-actions[bot]'


class Illisible(Exception):
    pass


def demander(url, entetes=None, corps=None, methode=None):
    """Rend (code, en-têtes, contenu). Seule porte vers le réseau : les tests la remplacent."""
    donnees = None if corps is None else json.dumps(corps).encode()
    requete = urllib.request.Request(url, donnees, {'User-Agent': 'LOD-FR-surveillance', **(entetes or {})}, method=methode)
    with urllib.request.urlopen(requete, timeout=60) as r:
        return r.status, {k.lower(): v for k, v in r.headers.items()}, r.read(4_000_000)


def court(texte, longueur=100):
    """Un texte venu d'ailleurs, sur une ligne, sans rien qui puisse appeler quelqu'un ou casser le ticket."""
    return re.sub(r'[^\w .,:+()/-]', '', re.sub(r'\s+', ' ', str(texte)))[:longueur].strip()


def cle_version(v):
    m = re.fullmatch(r'v?(\d+(?:\.\d+)*)(?:-([0-9A-Za-z.-]+))?(?:\+.*)?', v)
    if not m:
        raise Illisible(f'numéro de version illisible : {court(v)}')
    nombres = [int(n) for n in m[1].split('.')]
    while nombres and not nombres[-1]:
        nombres.pop()
    suite = [(0, int(s), '') if s.isdigit() else (1, 0, s) for s in m[2].split('.')] if m[2] else []
    return nombres, not suite, suite


def fait_hd(v, lire):
    c = v['composants']['hd']
    d = json.loads(lire(v['surveillance']['hd'])[2])
    if cle_version(d['version']) <= cle_version(c['version']):
        return None
    nom = court(d['version'], 40)
    return {'cle': f'hd {nom}', 'titre': f'LOD HD Player {nom} est sorti', 'lignes': [
        f'Version testée ici : {c["version"]}', f'Version publiée : {nom}', f'Taille : {int(d["bytes"])} octets', f'SHA-256 annoncé : {court(d["sha256"], 64)}', f'Page : {c["page"]}']}


def fait_severed(v, lire):
    c = v['composants']['severed']
    d = json.loads(lire(SEVERED)[2])
    version = d['tag_name'].removeprefix('release-')
    if cle_version(version) <= cle_version(c['version']):
        return None
    nom = court(version, 40)
    return {'cle': f'severed {nom}', 'titre': f'Severed Chains {nom} est sorti', 'lignes': [
        f'Version testée ici : {c["version"]}', f'Version publiée : {nom}', f'Date : {court(d.get("published_at", ""))}', f'Page : {c["page"]}']}


def fait_java(v, lire):
    """La même grande version de Java : en changer demande un nouveau moteur, pas une mise à jour."""
    c = v['composants']['java']
    publies = json.loads(lire(JAVA.format(int(c['version'].split('.')[0])))[2])
    if not publies:
        raise Illisible('aucune version proposée')

    def cle(version):
        return cle_version(version), int(version.partition('+')[2] or 0)
    version = publies[0]['release_name'].removeprefix('jdk-')
    if cle(version) <= cle(c['version']):
        return None
    nom, paquet = court(version, 40), publies[0]['binary']['package']
    return {'cle': f'java {nom}', 'titre': f'Java {nom} est sorti', 'lignes': [
        f'Version testée ici : {c["version"]}', f'Version publiée : {nom}', f'Taille : {int(paquet["size"])} octets', f'SHA-256 annoncé : {court(paquet["checksum"], 64)}', f'Page : {c["page"]}']}


def fait_pack(v, lire):
    c = v['composants']['pack4k']
    code, entetes, _ = lire(c['url'], {'Range': 'bytes=0-0'})
    taille = re.fullmatch(r'bytes 0-0/(\d+)', entetes.get('content-range', ''))
    if code != 206 or not taille:
        raise Illisible('Google Drive a répondu une page web au lieu du fichier')
    nom = re.search(r'filename="([^"]*)"', entetes.get('content-disposition', ''))
    vu = {'nom': nom[1] if nom else c['nom'], 'octets': int(taille[1]), 'modifie': parsedate_to_datetime(entetes['last-modified']).strftime('%Y-%m-%dT%H:%M:%SZ')}
    if all(vu[k] == c[k] for k in vu):
        return None
    return {'cle': f'pack4k {vu["modifie"]} {vu["octets"]}', 'titre': f'Le pack 4K a changé le {vu["modifie"][:10]}', 'lignes': [
        f'Fichier testé ici : {c["nom"]}, {c["octets"]} octets, {c["modifie"]}', f'Fichier en ligne : {court(vu["nom"])}, {vu["octets"]} octets, {vu["modifie"]}', f'Page : {c["page"]}']}


SOURCES = {'LOD HD Player': fait_hd, 'Severed Chains': fait_severed, 'Java': fait_java, 'Pack 4K': fait_pack}


def chercher(versions, lire):
    faits, pannes = [], []
    for nom, source in SOURCES.items():
        try:
            fait = source(versions, lire)
            if fait:
                faits.append(fait)
        except (Illisible, OSError, ValueError, KeyError, TypeError, AttributeError) as e:
            pannes.append(f'{nom} : {type(e).__name__} {e}')
    return faits, pannes


def marque(fait):
    return f'<!-- surveillance-amont: {fait["cle"]} -->'


def corps(fait):
    return '\n'.join([marque(fait), 'Une nouvelle version est en ligne. Elle n\'est pas proposée aux joueurs tant que `launcher/versions.json` ne la contient pas.', '',
                      *(f'- {l}' for l in fait['lignes']), '', 'À faire : essayer la nouvelle version, mettre à jour `launcher/versions.json`, puis publier.', ''])


def tickets_connus(depot, github):
    """Tous les tickets écrits par ce programme, ouverts ou fermés. Un ticket d'une autre personne qui recopie la marque ne compte pas."""
    connus, page = [], 1
    while True:
        lot = json.loads(github(f'{API}/repos/{depot}/issues?state=all&creator={AUTEUR.replace("[", "%5B").replace("]", "%5D")}&per_page=100&page={page}')[2])
        connus += [t for t in lot if 'pull_request' not in t and t['user']['login'] == AUTEUR]
        if len(lot) < 100:
            return connus
        page += 1


def signaler(faits, depot, github, dire=print):
    connus = tickets_connus(depot, github) if faits else []
    for fait in faits:
        texte = corps(fait)
        # Le plus ancien d'abord : c'est toujours le même ticket qui est complété.
        deja = sorted((t for t in connus if (t['body'] or '').startswith(marque(fait))), key=lambda t: t['number'])
        ouverts = [t for t in deja if t['state'] == 'open']
        if ouverts and ouverts[0]['body'].replace('\r\n', '\n').strip() != texte.strip():
            github(f'{API}/repos/{depot}/issues/{ouverts[0]["number"]}', corps={'body': texte}, methode='PATCH')
            dire(f'Complété, ticket {ouverts[0]["number"]} : {fait["titre"]}')
        elif deja:
            dire(f'Déjà signalé, ticket {deja[0]["number"]} : {fait["titre"]}')
        else:
            github(f'{API}/repos/{depot}/issues', corps={'title': fait['titre'], 'body': texte}, methode='POST')
            dire(f'Ouvert : {fait["titre"]}')


def principal(arguments, lire=demander, dire=print):
    a = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    a.add_argument('--depot', default=os.environ.get('GITHUB_REPOSITORY'))
    a.add_argument('--a-blanc', action='store_true')
    a.add_argument('--versions', type=Path, default=VERSIONS)
    a = a.parse_args(arguments)
    jeton = os.environ.get('GITHUB_TOKEN')
    if not a.a_blanc and not (jeton and re.fullmatch(r'[\w.-]+/[\w.-]+', a.depot or '')):
        dire('Il faut --depot et GITHUB_TOKEN, ou --a-blanc.')
        return 2

    # Le jeton ne part que vers l'adresse de l'API de GitHub.
    def github(url, corps=None, methode=None):
        return lire(url, {'Accept': 'application/vnd.github+json', 'Authorization': f'Bearer {jeton}'}, corps, methode)

    faits, pannes = chercher(json.loads(a.versions.read_text(encoding='utf-8')), lire)
    for p in pannes:
        dire(f'Illisible : {p}')
    if not faits:
        dire('Rien de nouveau.')
    if a.a_blanc:
        for fait in faits:
            dire(f'À signaler : {fait["titre"]}\n{corps(fait)}')
    else:
        signaler(faits, a.depot, github, dire)
    # Drive refuse souvent une journée puis revient. Une panne partout veut dire que ce programme ne surveille plus rien.
    return 1 if len(pannes) == len(SOURCES) else 0


if __name__ == '__main__':
    sys.exit(principal(sys.argv[1:]))
