# Contrat du launcher (version 1)

Launcher Windows de Legend of Dragoon FR. Windows PowerShell 5.1 et WPF, rien à installer. Le noyau tourne aussi sous PowerShell 7, pour les tests.

## Règles générales
- La fenêtre (`Fenetre.ps1`) ne fait aucun travail long. Elle lance `Tache.ps1` dans un autre processus et lit son fichier de suivi.
- Fichiers `.ps1` : UTF-8 avec BOM, fins de ligne CRLF. JSON, XAML, Markdown : UTF-8 sans BOM, lus en UTF-8 explicite.
- Textes affichés : français simple, « tu », phrases courtes, sans tiret long.
- Rien n'est écrit hors de la racine, sauf le raccourci du Bureau si l'utilisateur le demande. Aucun droit administrateur. Aucune donnée envoyée.
- Exception : si le chemin a un accent et que Windows n'en donne pas de nom court, Java reçoit un dossier `lod-fr-…` dans le dossier temporaire de Windows, effacé à la fin, et le décodeur vidéo du jeu garde son cache dans le profil de l'utilisateur (`.javacpp`).
- Le launcher n'efface que ce qu'il a posé. Avant d'effacer un dossier, il regarde ce qu'il contient : un fichier inconnu arrête la tâche (`fichiers-a-toi`) sans rien effacer, ou reste en place. Des images de disque rangées dans un dossier du tableau ci-dessous sont refusées dès `chercher-disques`. `disques/` n'est jamais effacé, sauf vide : il devient `disques.avant-<date>/`, que le joueur efface lui-même. Limites connues : une texture du pack 4K remplacée par une autre de même taille n'est pas reconnue, et une copie de parties inachevée (`sauvegardes/<date>.tmp`) est effacée.
- Aucun lien (jonction, lien symbolique) entre la racine et un fichier à écrire ou à effacer : `lien-refuse`. Limite connue : ce que Java et Python écrivent dans `cinematiques-outils/travail/` et `disques/files/` n'est contrôlé qu'au niveau du dossier.
- Les cinématiques déjà faites sont à côté de l'archive, jamais dedans, et chacune est verrouillée par les disques du joueur : voir « Pack de cinématiques ».
- Tout ce qui est téléchargé puis exécuté a une empreinte SHA-256 dans `versions.json`, `pack4k.json` ou `cinematiques/outils.json`, contrôlée au téléchargement. Les outils vidéo déjà installés ne sont pas contrôlés de nouveau.
- Aucun fichier du jeu, aucune vidéo, aucun modèle ni module tiers dans l'archive publiée. Les modèles HD sculptés pour cette version sont dans `lod-fr.jar` : rien à installer à part. Le dépôt contient en plus deux fichiers repris tels quels de Severed Chains, `gfx/intro.mp4` et `patches/replacements/chester.tim` : voir `THIRD_PARTY.md`.
- Chemins avec espaces, accents et apostrophes acceptés partout.

## Dossiers (la racine est le dossier décompressé par l'utilisateur)
| Chemin | Contenu |
|---|---|
| `Legend of Dragoon FR.cmd` | ouvre la fenêtre |
| `launcher/` | scripts, remplacé en bloc par une mise à jour. `fichiers.json`, écrit par `construire.py`, liste ce qui est livré : tout autre fichier est au joueur |
| `launcher.precedent/` | version d'avant, pour revenir |
| `launcher.nouveau/` | seulement pendant une mise à jour, toujours entier : si `launcher/` manque, le `.cmd` le renomme en `launcher/` |
| `cinematiques-outils/` | seulement si le joueur améliore ses vidéos : Python, SeedVR2, ses modèles et le travail en cours. S'efface d'un coup |
| `mise-a-jour.json` | seulement pendant une mise à jour : `Resume-MiseAJour` la finit après une coupure. `installation.json` écrit, elle est validée : un journal qui reste est seulement effacé |
| `moteur/<version>/` | `lod-fr.jar`, `lang/*.fr.lang`. Comme les trois suivants, porte `pose.json` (composant et version posés par le launcher) : le ménage laisse tout autre dossier |
| `java/<version>/` | Java, dossier `bin` directement dedans |
| `hd/<version>/` | `runtime/` et `state/` dépliés du paquet LOD HD Player |
| `severed/<version>/` | les deux fichiers de Severed Chains que le paquet HD ne contient pas |
| `etat/` | dossier d'état du moteur : `saves/`, `videos/`, réglages du jeu, fichiers gérés. `videos/images.json` : le nombre d'images attendu de chaque vidéo améliorée. Une vidéo rendue sans les doubles des disques en a 6 pour 5, et compte aussi comme faite |
| `disques/files/` | données extraites des 4 disques. `patches/moteur.txt` dit quelles versions ont corrigé les scripts ; il manque pendant qu'elles sont refaites |
| `disques.tmp/`, `disques-copie.tmp/` | seulement pendant l'installation : extraction en cours, et copie des images que le moteur ne peut pas lire sur place (OneDrive, lien) |
| `pack4k/` | pack de qmqz : `Disc1-4K/`, `Discs2-4-4K/`, `ArenaHD/`, `mods/`, et `etat.json` (groupes voulus, fichiers déjà contrôlés) |
| `telechargements/` | téléchargements en cours, reprise possible. Pour le pack de cinématiques, une vidéo à la fois : `<sha256>.partiel`, puis `NOM.lodv`, puis `<sha256Video>.mp4` pendant le déverrouillage. Tout s'efface quand la vidéo est dans le jeu |
| `sauvegardes/<date>/` | copies de `etat/saves` faites avant chaque changement de version du jeu (pas pour le pack 4K seul). `copies.json` garde leur empreinte : une copie faite ou changée par le joueur ne s'efface pas |
| `journaux/` | journaux et fichiers de suivi |
| `installation.json` | ce qui est installé |
| `reglages.json` | choix de l'utilisateur |

`hd/<version>/runtime`, `etat` et `disques` ne doivent jamais se contenir l'un l'autre : le moteur le refuse.

## Lancer une tâche
`powershell.exe -NoProfile -ExecutionPolicy Bypass -File launcher\Tache.ps1 -Racine <dossier> -Action <action> -Demande <fichier.json> -Suivi <fichier.jsonl>`

- `-Demande` peut manquer quand l'action n'attend rien.
- Suivi : une ligne JSON par événement, ajoutée à la fin. Annuler : créer le fichier `<Suivi>.annuler`.
- Code de sortie : 0 réussi, 1 erreur expliquée, 2 annulé.
- Une seule tâche qui écrit à la fois (verrou). `etat`, `chercher-disques`, `chercher-reprise` et `chercher-maj` ne prennent pas le verrou.

### Lignes de suivi
| `type` | Champs |
|---|---|
| `etape` | `id`, `titre`, `n`, `sur` |
| `progres` | `id`, `fait`, `total` (octets ou éléments), `unite` (`octets` ou `elements`), `debit` (octets/s), `reste` (secondes ou null) |
| `info` | `texte` |
| `attention` | `texte` |
| `video` | `nom` : cette cinématique vient d'entrer dans le jeu |
| `fichier-requis` | `id`, `texte`, `url`, `nom`, `octets` : le téléchargement automatique est refusé. La tâche finit ensuite avec le code `fichier-requis` ; la fenêtre ouvre l'adresse, demande le fichier et relance avec son chemin. Pendant `mettre-a-jour` et `verifier`, la tâche peut finir par `fin` : le reste a réussi |
| `jeu` | `pid` : le jeu est lancé |
| `fin` | `ok` (bool), `resultat` (objet) |
| `erreur` | `code`, `texte`, `aide` : toujours la dernière ligne en cas d'échec |
| `annule` | toujours la dernière ligne après une annulation |

### Actions
| Action | Demande | Résultat |
|---|---|---|
| `etat` | rien | `{installe, versions:{moteur,hd,java,severed,pack4k}, precedent:{...} ou null, disques:bool, place:{base,pack4k} (octets que demanderait l'installation du jeu, puis du pack entier, ou null), pack4k:{present,complet,groupes:[...],nouveaux:[...]}, videos:[noms], videosPossibles:{ok,raison}, videosPretes:{disponible, octets, videos:[{nom,octets}]} (le pack de cinématiques : ce qu'il reste à télécharger, en tout et par vidéo), reglages, avertissements:[textes]}` en moins d'une seconde, sans rien écrire |
| `chercher-disques` | `{dossier}` | `{disques:[{numero,volume,chemin,copie,octets}], manquants:[numeros], problemes:[{chemin,texte}]}` |
| `chercher-reprise` | `{disques:[4 chemins]}` : la dernière demande, seulement si l'installation est incomplète | `{ok}` : les 4 images sont là |
| `installer` | `{disques:[4 chemins dans l'ordre], pack4k:{choisi,archive ou null,groupes}, raccourci}` | même objet que `etat` |
| `regler` | `{reglages}` | `reglages` validés |
| `jouer` | `{mode:'hd' ou 'origine'}` | `{code}` à la fermeture du jeu |
| `verifier` | `{reparer}` | `{problemes:[textes], repares:[textes]}` |
| `chercher-maj` | rien | `{composants:[{id,nom,installee,disponible,etat,octets,nouveautes:[...],page}]}` avec `etat` = `a-jour`, `disponible` ou `non-testee`. Hors ligne : liste vide et une ligne `attention`. Aucune version de LOD-FR publiée (404) : une ligne `attention`, et les modèles HD et le pack 4K sont regardés quand même |
| `mettre-a-jour` | `{composants:[ids]}` | même objet que `etat`, plus `{relancer:bool}` quand le launcher a changé |
| `revenir` | rien : remet la version d'avant, sans toucher aux parties | même objet que `etat`, plus `{relancer:bool}` |
| `pack4k` | `{archive ou null, groupes:[...]}` installe ou complète | même objet que `etat` |
| `pack4k-retirer` | rien | même objet que `etat` |
| `cinematiques-preparer` | rien : installe les outils d'amélioration | `{ok}` |
| `cinematiques` | `{videos:[noms]}` | `{faites:[...], echecs:[{nom,texte}]}` |
| `cinematiques-telecharger` | `{videos:[noms]}`, ou rien pour toutes : prend les vidéos déjà faites | le même. Une vidéo entière déjà dans le jeu n'est ni reprise ni remplacée. Incomplète ou illisible, elle est gardée sous un autre nom avant d'être remplacée. Une vidéo ratée n'arrête pas les autres, mais deux pannes de connexion de suite arrêtent la tâche. Pack pas publié ou absent du serveur (404) : `cinematiques-absentes`. Jeu ouvert : `jeu-ouvert` |

## `reglages.json`
`{"schema":1,"mode":"hd","formesRondes":true,"effetsHD":true,"pack4k":{"actif":true,"groupes":["decors","arenes","monde","terrain","reperes","personnages","menus","combats","sorts","boss","ecran","titre"]},"videosHD":true,"chercherMaj":true}`

`formesRondes` : les personnages et les monstres sans modèle HD sont arrondis par le moteur (`-Dlod.smooth=true`), seulement en mode `hd`.

Groupes du pack 4K proposés : ceux ci-dessus. Dans `menus`, le moteur redessine en français les mots que le pack remettrait en anglais. Les titres de chapitres et le cinéma du pack ne sont jamais activés : les titres français sont dessinés par le moteur.

## `installation.json`
`{"schema":1,"versions":{"moteur":"...","hd":"...","java":"...","severed":"...","pack4k":"..." ou null},"precedent":{"moteur":"...","hd":"...","java":"...","severed":"...","sauvegarde":"<date>" ou null} ou null,"disques":"sces-03044-fr-v1" ou null}`. Écrit de façon atomique, en dernier, seulement quand l'étape est contrôlée.

## `versions.json`
Copie livrée dans `launcher/versions.json`. La version publiée est à `https://github.com/Nicleox/LOD-HD-Player-FR/releases/latest/download/versions.json` et contient en plus l'adresse, la taille et l'empreinte de l'archive du moteur (impossible dans la copie livrée, qui est dans cette archive). Une seule version de `versions.json` décrit un ensemble testé : moteur et modèles HD vont toujours ensemble.

## Pack de cinématiques
Les 18 vidéos déjà améliorées, sans leur son, à télécharger une par une. `tools/french/pack_videos.py` fabrique les fichiers `NOM.lodv` et `pack.json`, à l'identique à chaque fois. `launcher/cinematiques/pack.json` en est la copie livrée :

`{"schema":1,"version":"1","publie":false,"page":"https://...","fichiers":[{"nom":"DEMOH","url":"https://.../DEMOH.lodv","octets":...,"sha256":"...","octetsVideo":...,"sha256Video":"...","images":1382}]}`

- `octets` et `sha256` décrivent le fichier `.lodv`, `octetsVideo` et `sha256Video` la vidéo déverrouillée, `images` son nombre d'images (`rendues` dans `liste.json`).
- `publie:false`, un catalogue absent, abîmé ou inattendu : la fenêtre ne propose rien et l'action refuse. Adresses en `https` seulement, sauf `http://127.0.0.1` pour les essais. Chaque renvoi du serveur est contrôlé avant d'être suivi : jamais de `https` vers `http`, ici comme pour tous les téléchargements.
- Clé : HMAC-SHA256 de tout le fichier `disques/files/STR/NOM.IKI`, avec pour clé HMAC le texte UTF-8 `LOD-FR videos 1|NOM`. 32 octets.
- `NOM.lodv` : 16 octets de départ (IV), puis la vidéo en AES-256-CBC, PKCS7. Départ : les 16 premiers octets de HMAC-SHA256(clé, `iv|` suivi de `sha256Video`).
- Deux contrôles : `sha256` à l'arrivée, `sha256Video` après le déverrouillage, dans `telechargements/`. Rien d'autre n'entre dans `etat/videos/`.
- Limite du verrou : sans le fichier exact du disque, la vidéo est illisible. Ce n'est pas une protection absolue. Celui qui a ce fichier peut calculer la clé, et la vidéo déverrouillée est un MP4 ordinaire, qui se copie. Le verrou ne prouve pas non plus que le disque a été acheté.

## Archive publiée
`LOD-FR-v<version>.zip`, avec un seul dossier `LOD-FR/` : le `.cmd`, `LISEZ-MOI.txt`, `LICENSE`, `CREDITS`, `THIRD_PARTY.md`, `launcher/` (sans `tests/`), `moteur/<version>/`.

## Qui possède quoi
| Lot | Fichiers |
|---|---|
| Base (contrôleur) | `CONTRAT.md`, `versions.json`, `noyau/Commun.ps1`, `tests/Lancer-Tests.ps1`, `tests/Commun.Tests.ps1` |
| A noyau | `Tache.ps1`, `noyau/Disques.ps1`, `noyau/Installation.ps1`, `noyau/Etat.ps1`, `noyau/Jeu.ps1`, leurs tests |
| B mises à jour et 4K | `noyau/MiseAJour.ps1`, `noyau/Pack4K.ps1`, `noyau/Titres.ps1`, `pack4k.json`, `titres/`, `tools/french/{catalogue_4k,titres,surveiller}.py`, `.github/workflows/surveillance-amont.yml`, leurs tests |
| C fenêtre | `Fenetre.ps1`, `Fenetre.xaml`, `Style.xaml`, `images/`, `Legend of Dragoon FR.cmd`, leurs tests |
| D cinématiques | `noyau/Cinematiques.ps1`, `cinematiques/`, `tools/french/pack_videos.py`, `legend/game/fmv/*` côté Java, leurs tests |
| E publication | `tools/french/construire.py`, `README.md`, `docs/francais/`, `LISEZ-MOI.txt`, `.github/workflows/tests-francais.yml`, modèles de tickets |

### Fonctions que les lots s'échangent
`Tache.ps1` (A) charge `Commun.ps1` puis tous les `noyau/*.ps1`, et appelle selon l'action. Chaque fonction reçoit `$Chemins` (de `Get-Chemins`) et `$Demande` (objet ou `$null`) et rend l'objet `resultat`.

| Fonction | Lot | Action |
|---|---|---|
| `Get-EtatInstallation $Chemins` | A | `etat` |
| `Find-Disques $Dossier $Chemins` | A | `chercher-disques` |
| `Test-Reprise $Chemins $Demande` | A | `chercher-reprise` |
| `Install-Tout $Chemins $Demande` | A | `installer`, appelle `Install-Pack4K` si choisi |
| `Set-Reglages $Chemins $Demande` | A | `regler` |
| `Start-Jeu $Chemins $Demande` | A | `jouer`, appelle `Get-Options4K` |
| `Test-Installation $Chemins $Demande` | A | `verifier`, appelle `Test-Pack4K` |
| `Install-Composant $Chemins $Id $Composant` | A | pose `java`, `severed`, `hd` ou `moteur` dans son dossier de version, sans toucher `installation.json` |
| `Update-EtatGere $Chemins $VersionHd $VersionMoteur` | A | remet dans `etat/` les fichiers gérés, sans toucher aux sauvegardes, réglages du jeu ni vidéos |
| `Find-MisesAJour $Chemins` | B | `chercher-maj` |
| `Update-Composants $Chemins $Demande` | B | `mettre-a-jour` |
| `Restore-Precedent $Chemins` | B | `revenir` |
| `Install-Pack4K $Chemins $Demande` | B | `pack4k` |
| `Remove-Pack4K $Chemins` | B | `pack4k-retirer` |
| `Get-Options4K $Chemins $Reglages` | B | rend les options Java (tableau de textes), vide si inactif |
| `Get-EtatPack4K $Chemins` | B | rend `{present,complet,groupes,nouveaux}` vite, sans calcul d'empreinte. `nouveaux` : les parties du catalogue jamais installées, vide s'il manque des fichiers |
| `Test-Pack4K $Chemins $Reparer` | B | rend `{problemes,repares}` |
| `Initialize-Cinematiques $Chemins` | D | `cinematiques-preparer` |
| `Invoke-Cinematiques $Chemins $Demande` | D | `cinematiques` |
| `Receive-Cinematiques $Chemins $Demande` | D | `cinematiques-telecharger` |
| `Get-EtatCinematiques $Chemins` | D | rend `{videos:[noms], possible:{ok,raison}, pretes:{disponible,octets,videos}}` en moins d'une demi-seconde |

Une fonction d'un autre lot qui manque encore (`Get-Command` ne la trouve pas) donne une valeur vide, jamais un plantage.
