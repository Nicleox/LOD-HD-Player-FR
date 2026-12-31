# Publier une version

L'exemple est `0.1.0-beta`. Remplace-le partout. Précise toujours le dépôt avec `-R` : dans une copie, `gh` peut viser celui de l'amont.

## Une seule fois, avant la première version

- [ ] Branche par défaut : `main`. Onglet Issues activé dans les réglages : GitHub le coupe dans les copies.
- [ ] Signalement privé des failles activé (Settings, Security), car `SECURITY.md` y renvoie.
- [ ] Onglet Actions : active les workflows, puis coupe tout de suite les deux de l'amont qui réagissent à une publication.

```sh
gh workflow disable r2-release-mirror.yml -R Nicleox/LOD-HD-Player-FR
gh workflow disable verify-release.yml -R Nicleox/LOD-HD-Player-FR
gh workflow list --all -R Nicleox/LOD-HD-Player-FR
```

Le premier envoie les fichiers sur le serveur de l'amont, le second attend ses noms de fichiers. Ils restent dans le dépôt, sans modification, pour que les fusions passent sans conflit. `ci.yml` est gardé : il ne fait que lire, sur les pull requests, et contrôle la compatibilité avec les modules.

## Préparer

- [ ] `launcher/versions.json` : `version`, `date`, `nouveautes`, et `version` et `nom` du composant `moteur`.
- [ ] `README.md` et `docs/francais/annonce.md` à jour : nouveautés, essais faits, limites.
- [ ] Tests verts : la liste est dans [developper.md](developper.md).
- [ ] Aucun nom de personne ou d'ordinateur : `git grep -niE 'prénom|nom-du-pc'`, avec les tiens. Le script ne cherche que le compte et l'ordinateur qui construisent.
- [ ] Captures relues : pas de nom, de chemin personnel ni de notification.
- [ ] Tout est enregistré et envoyé sur `main`, et le workflow « Tests français » est vert.

## Construire deux fois

```sh
./gradlew clean jar -PbuildCommit=$(git rev-parse HEAD)
python3 tools/french/construire.py 0.1.0-beta ../sortie
python3 tools/french/construire.py 0.1.0-beta ../sortie2
cmp ../sortie/SHA256SUMS.txt ../sortie2/SHA256SUMS.txt
```

- [ ] Les deux constructions sont identiques.
- [ ] Sur un Windows sans rien d'installé : décompresser le ZIP, installer avec les quatre disques, jouer, sauvegarder, fermer, relancer.
- [ ] Depuis la version précédente : mettre à jour, retrouver ses sauvegardes, revenir en arrière.

## Publier

```sh
gh release create v0.1.0-beta -R Nicleox/LOD-HD-Player-FR --draft --latest \
  --target $(git rev-parse HEAD) --title "0.1.0-beta" --notes-file docs/francais/annonce.md \
  ../sortie/LOD-FR-v0.1.0-beta.zip ../sortie/versions.json ../sortie/SHA256SUMS.txt
```

- [ ] Relire le brouillon sur GitHub, puis le publier.
- [ ] Ne pas cocher « pre-release », même pour une bêta : le launcher cherche la version marquée « Latest », et GitHub n'y met jamais une pre-release.
- [ ] L'étiquette est sur le commit affiché par `construire.py`. C'est elle qui donne les sources, « Source code (zip) », demandées par l'AGPL : ne jamais la déplacer ni l'effacer.

## Contrôler

Dans un dossier vide, sans compte GitHub :

```sh
B=https://github.com/Nicleox/LOD-HD-Player-FR/releases/latest/download
curl -fLO $B/LOD-FR-v0.1.0-beta.zip -fLO $B/versions.json -fLO $B/SHA256SUMS.txt
sha256sum -c SHA256SUMS.txt
```

- [ ] Les empreintes sont bonnes, et une installation précédente propose la nouvelle version.
- [ ] Si `launcher/cinematiques/pack.json` a changé : les fichiers `.lodv` sont en ligne dans [LOD-FR-Cinematiques](https://github.com/Nicleox/LOD-FR-Cinematiques) AVANT le launcher, sous une nouvelle étiquette. Ceux d'une étiquette publiée ne changent jamais, les anciens launchers s'en servent.
- [ ] Un problème après la publication : ne remplace aucun fichier, publie un nouveau numéro.
