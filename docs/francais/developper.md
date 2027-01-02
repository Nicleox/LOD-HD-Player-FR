# Guide du développeur

Cette version est tirée de [LOD HD Player Chinese](https://github.com/daemon2007/LOD-HD-Player-Chinese). Ce qui est propre au français tient dans quelques fichiers, pour pouvoir reprendre les nouveautés de l'amont.

Aucun fichier du jeu, aucun texte recopié des disques et aucun module tiers n'entre dans le dépôt. Les modèles HD qu'il contient ont été sculptés pour cette version.

## Compiler et tester

Il faut un JDK 25. Sous Windows, remplace `./gradlew` par `.\gradlew.bat`. Aucun de ces tests n'a besoin des disques.

| Commande | Rôle |
|---|---|
| `./gradlew jar` | moteur, dans `build/libs/lod-game-snapshot.jar` |
| `./gradlew frenchTest` | tests français du moteur |
| `./gradlew releaseInfrastructureTest` | tests de lancement et de contrôle des fichiers, communs avec l'amont |
| `./gradlew packagedArtifactCheck apiCompatibilityCheck` | le moteur reste compatible avec les modules du pack 4K |
| `powershell -File launcher\tests\Lancer-Tests.ps1` | launcher, sous Windows PowerShell 5.1 |
| `pwsh -File launcher/tests/Lancer-Tests.ps1` | launcher, sous PowerShell 7, Linux compris |
| `python3 -m unittest discover -s tools/french` | outils Python |

`frenchTest` tourne à part, car la langue des disques est fixée au démarrage de Java. Un nouveau test français s'appelle `French…Test.java`.

## Comment les disques français sont lus

Rien de français n'est actif sans l'option Java `-Dlod.discs=french`. Elle vaut pour l'extraction et pour le jeu.

- **Disques** : `legend/game/unpacker/FrenchDiscs.java` reconnaît les quatre disques, donne les adresses propres au programme français et l'ordre des caractères. Une autre édition est refusée. Les fichiers extraits portent la marque `sces-03044-fr-v1`.
- **Noms et descriptions** : `src/main/resources/french/disc-text.tsv` dit où se trouve chaque texte (clé, fichier, adresse), sans jamais contenir le texte. `legend/game/i18n/FrenchMenus.java` le lit dans les fichiers extraits par le joueur.
- **Textes absents des disques** : `lang/*.fr.lang` pour les menus ajoutés par Severed Chains, `src/main/resources/french/menus.lang` pour les textes écrits dans le code, `tools/lang/title_menu_fr.py` pour l'image du menu titre.
- **Titres de chapitres** : redessinés en HD par `tools/french/images/chapitres.py`, affichés par `legend/game/submap/FrenchChapterPictures.java`.
- **Menus HD** : le module du pack 4K écrit neuf mots en anglais. `legend/game/inventory/FrenchLabels.java` met les nôtres à la place, dessinés par `tools/french/images/libelles.py`.
- **Carte de sauvegarde avec les menus HD** : le module dessine trois des quatre morceaux du coin coupé au mauvais endroit, `SaveCardCorner.java` les remplace. Il ne change les portraits qu'une fois la partie lancée, `HdPortraits.java` lit les mêmes images dans le module du joueur pour les écrans « Campagnes » et « Charger ».
- **Cinématiques** : les vidéos des disques européens mélangent les images voisines, d'où un double qui suit les mouvements. `launcher/cinematiques/nettoyer.py` retrouve les images de départ, six pour cinq, avant l'agrandissement. `nettoyage.json` contient les mesures faites une fois sur les quatre disques : le rythme du mélange, les plans et les coupes. `legend/game/fmv` reconnaît ces vidéos à leur nombre d'images et les lit à 15 images par seconde. `tools/french/pack_videos.py` fabrique le pack à télécharger : voir « Pack de cinématiques » dans le contrat du launcher.
- **Modèles HD sculptés pour cette version** : huit modèles de personnages dans `src/main/resources/legend/game/npc/sculptures` ([mode d'emploi](../npc-rule-preview.md#add-a-sculpture-to-the-engine)), le dragon de la forêt, les oiseaux, les feuilles et deux épées dans `src/main/resources/legend/game/tmd/rigid` ([format](../rigid-hd-parts.md)). `TmdSmoother` arrondit les autres modèles au chargement, avec `-Dlod.smooth=true`. Après avoir ajouté ou changé une forme, regarde-la puis lance `python3 tools/french/formes_hd.py` : `construire.py` refuse celles qui ne sont pas dans `formes-hd.json`.
- **Textures de personnages** : celles du pack sont faites pour les modèles d'origine. `UserNpcReplacement.replacesAppearance` les refuse à ceux qui ont un modèle HD, sinon il disparaîtrait.
- **Correctifs de scripts** : ceux de Severed Chains (`patches/scripts`) sont écrits pour les disques américains. `RelocatingPatcher` les replace dans les scripts français. Un correctif qui ne trouve pas sa place est passé et noté dans le journal. Une version adaptée va dans `src/main/resources/legend/game/unpacker/french/scripts`, au même chemin que l'originale.
- **Contrôle** : `legend/game/release/FrenchNativeData.java` vérifie les fichiers extraits avant de lancer le jeu.

## Launcher

[launcher/CONTRAT.md](../../launcher/CONTRAT.md) fait foi : dossiers, actions, fichiers de réglages. En bref, la fenêtre (`Fenetre.ps1`) ne fait aucun travail long. Elle lance `Tache.ps1` dans un autre processus et lit son fichier de suivi. Le travail est dans `launcher/noyau`, avec un fichier de tests par fichier dans `launcher/tests`.

`launcher/versions.json` décrit un ensemble testé. Le moteur contrôle les fichiers HD avec son propre catalogue (`src/main/resources/legend/game/release/release-catalog-v1.json`) : le moteur et les modèles HD changent toujours ensemble.

## Construire une version

Tout doit être enregistré dans git. Le moteur note le commit dont il vient, et le script refuse un moteur qui ne correspond pas aux sources.

```sh
./gradlew clean jar -PbuildCommit=$(git rev-parse HEAD)
python3 tools/french/construire.py 0.1.0-beta ../sortie
```

Le dossier de sortie reçoit l'archive, le `versions.json` publié et `SHA256SUMS.txt`. La même archive sort à chaque construction du même commit, sur le même ordinateur. Un nouveau fichier de `launcher/` doit être ajouté à la liste de `tools/french/construire.py`, sinon la construction s'arrête. Pour publier, voir [publier.md](publier.md).

## Reprendre une nouvelle version de l'amont

```sh
git remote add amont https://github.com/daemon2007/LOD-HD-Player-Chinese
git fetch amont
git switch -c fusion-amont
git merge amont/main
```

1. Conflits attendus : `README.md` et `.github/ISSUE_TEMPLATE/problem.yml`. Garde les nôtres avec `git checkout --ours <fichier>`, puis `git add <fichier>`.
2. Reporte les nouveautés du README chinois dans `docs/amont/README.md`. Git fait suivre celles du README anglais dans `docs/amont/README.en.md` ; en cas de conflit, garde le nouveau texte et les liens en `../../`.
3. Dans `launcher/versions.json`, mets à jour le composant `hd` avec la version de [LOD HD Player](https://github.com/daemon2007/LOD-HD-Player/releases) que ce moteur attend : adresse, taille et empreinte.
4. Relance tous les tests, puis fais une installation complète avec les disques. Compare le nombre de correctifs de scripts posés et passés dans le journal.
5. Regarde les nouveaux fichiers de `.github/workflows` : ce qui publie ou envoie quelque chose se désactive, voir [publier.md](publier.md).
