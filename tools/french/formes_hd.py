"""Liste les formes HD sculptées pour cette version, avec leur empreinte : python3 tools/french/formes_hd.py

À relancer après avoir ajouté ou changé une forme, et après l'avoir regardée. construire.py refuse toute forme absente de formes-hd.json,
ou différente de celle qui y est notée : un essai, ou le modèle de quelqu'un d'autre, ne part pas par erreur chez les joueurs.
"""
import hashlib
import json
from pathlib import Path

import construire


def main():
    ressources = construire.DEPOT / 'src/main/resources'
    formes = {}
    for dossier in construire.DOSSIERS_FORMES:
        for chemin in sorted(p for p in (ressources / dossier).rglob('*') if p.is_file()):
            nom = chemin.relative_to(ressources).as_posix()
            construire.controler_forme(nom, chemin.read_bytes())
            formes[nom] = hashlib.sha256(chemin.read_bytes()).hexdigest()
    (construire.DEPOT / construire.FORMES).write_text(json.dumps(formes, indent=1) + '\n', encoding='utf-8')
    print(f'{len(formes)} fichiers notés dans {construire.FORMES}')


if __name__ == '__main__':
    main()
