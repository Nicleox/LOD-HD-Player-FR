# Legend of Dragoon FR

*Unofficial Windows version of The Legend of Dragoon for people who own the four French discs (SCES-03044 to SCES-33044). The launcher, the menus and this page are in French only. It is based on [LOD HD Player](https://github.com/daemon2007/LOD-HD-Player) and [Severed Chains](https://github.com/Legend-of-Dragoon-Modding/Severed-Chains). For the English game, use those projects. No game files are included or linked here.*

Joue à The Legend of Dragoon en français sur ton PC, avec tes quatre disques français, des personnages en HD et, si tu veux, des décors en 4K.
Un launcher t'aide à choisir tes disques, puis télécharge et installe le reste.

**Créé par [Nicleox](https://github.com/Nicleox)**, à partir du travail des projets cités dans les [crédits](#crédits).

![Le launcher, prêt à jouer](docs/francais/images/accueil.png)

> [!WARNING]
> **C'est une bêta non officielle, et personne n'a encore fini le jeu avec cette version.** Sauvegarde souvent, dans plusieurs emplacements.

## Télécharger

**[Télécharger la dernière version](https://github.com/Nicleox/LOD-HD-Player-FR/releases/latest)** : prends le fichier `LOD-FR-v….zip`.

Les disques du jeu ne sont ni fournis ni téléchargés. Les demandes de fichiers du jeu ne recevront pas de réponse.

## Ce qu'il te faut

- Windows 10 ou 11, 64 bits.
- Tes quatre disques français, SCES-03044, SCES-13044, SCES-23044 et SCES-33044, en images `.bin` ou `.img`. Elles peuvent être dans OneDrive : le launcher les copie le temps de l'installation. Voir le [guide de la communauté](https://legendofdragoon.org/guides/disc-ripping/) (en anglais).
- De la place : environ 10 Go sans le pack 4K, une trentaine avec.
- Une connexion à Internet pour l'installation : environ 1,4 Go à télécharger, et 17 Go de plus pour le pack 4K.

## Installer

1. Fais un clic droit sur le ZIP, choisis **Extraire tout**, et mets le dossier `LOD-FR` où tu veux, hors de OneDrive. Par exemple `C:\Jeux`.
2. Ouvre `Legend of Dragoon FR.cmd`.
3. Choisis tes quatre disques, coche le pack 4K si tu le veux, et lance l'installation.

![Le choix du pack 4K et la place nécessaire](docs/francais/images/installation.png)

## Ce qui est en HD

| Partie du jeu | Aspect |
|---|---|
| Héros | Modèles HD |
| Figurants et monstres | 33 figurants, sur environ 550 modèles dans les lieux, et de rares boss sont en HD : à notre connaissance, personne n'en a publié d'autres. Le reste garde sa forme d'origine, avec des textures plus fines si tu prends le pack. Un soldat HD peut donc se tenir à côté d'un soldat anguleux |
| Décors, arènes de combat, carte du monde | 4K avec le pack, d'origine sans |
| Sorts, effets d'écran, image de titre | Améliorés avec le pack |
| Titres des chapitres | HD |
| Menus et dialogues | HD avec le pack, d'origine sans. En français dans les deux cas |
| Affichage pendant les combats | HD avec le pack, d'origine sans |
| Cinématiques | D'origine. Si ton PC le permet, le launcher peut les redessiner en HD, sans l'effet fantôme des disques européens |

![Le choix des décors 4K dans le launcher](docs/francais/images/decors-4k.png)

Le pack 4K est l'œuvre de **qmqz**. Il est gratuit et facultatif. Le launcher le prend à son [adresse officielle](https://drive.google.com/drive/folders/1CxU0UhbBCANn4AnsIKWYmYQwGX2cTgZl). Si elle ne répond pas, il existe deux adresses de secours acceptées par qmqz : [Google Drive](https://drive.google.com/file/d/116NG_674djfnOzG64J9LFJxvcxrS74uX/view) et [OneDrive](https://1drv.ms/u/c/b3012d88a0f49a69/IQCChYJ-1MfYTKGD2Kwjxk19AUSH_IOK_4qnl7ZhiYafLEo?e=VddH4W).

## Ce qui a été essayé, et les limites

- Le launcher a installé puis lancé le jeu sur un PC sous Windows 11, avec et sans le pack 4K.
- 684 cartes sur 684 essayées se chargent avec les décors 4K, sous Linux. 103 numéros de carte sont vides sur les CD, et les cartes 55 et 320 sont incomplètes d'origine.
- Des combats (attaque, magie, objets, transformation en Dragoon, victoire), les menus, deux boutiques et la sauvegarde ont été vus en français.
- Personne n'a encore fait une partie du début à la fin.
- Quelques corrections de scripts de Severed Chains ne s'appliquent pas aux disques français : des fautes d'anglais et des symboles de boutons.
- Ne range rien à toi dans le dossier du jeu, sauf tes parties dans `etat\saves` : une mise à jour ou une réparation remplace des dossiers entiers. Le launcher s'arrête quand il reconnaît un fichier qui n'est pas à lui, mais il ne peut pas tout reconnaître.
- Pour améliorer une seule cinématique, le launcher demande quand même la place de toutes celles qui restent.

## Mises à jour

Le launcher te dit quand une nouvelle version a été testée et te propose de l'installer. Il copie tes sauvegardes avant, et tu peux revenir à la version précédente. Tes disques ne sont pas redemandés.

## Questions

**Windows affiche un avertissement. Pourquoi ?**
Les fichiers ne sont pas signés : une signature reconnue par Windows est payante. Vérifie que le ZIP vient de cette page, puis choisis « Informations complémentaires » et « Exécuter quand même ». Ne désactive aucune protection de Windows. Pour contrôler le fichier, compare le résultat de `Get-FileHash` dans PowerShell avec `SHA256SUMS.txt`, publié à côté du ZIP.

**Google Drive refuse le pack 4K. Que faire ?**
Google limite les fichiers très demandés. Attends un peu, parfois 24 heures, puis relance l'installation du pack. Si tu as déjà le ZIP, choisis « J'ai déjà le fichier ». Le jeu marche sans ce pack.

**Où sont mes sauvegardes ?**
Dans `LOD-FR\etat\saves`. Les copies faites avant chaque nouvelle version du jeu sont dans `LOD-FR\sauvegardes`.

**Comment désinstaller ?**
Ferme le jeu et le launcher. Copie `etat\saves` ailleurs si tu veux garder tes parties, puis efface le dossier `LOD-FR` et le raccourci du Bureau si tu en as créé un.

**Puis-je partager mon dossier installé ?**
Non. Après l'installation, il contient les données de tes disques. Partage plutôt l'adresse de cette page.

## Signaler un problème

[Ouvre un ticket ici](https://github.com/Nicleox/LOD-HD-Player-FR/issues), avec le rapport copié depuis le launcher. Ne joins ni disque, ni fichier du jeu.

Les problèmes de cette version se signalent ici, pas à Severed Chains, à daemon2007 ou à qmqz : ils n'y sont pour rien.

## Crédits

**[Nicleox](https://github.com/Nicleox)** est le créateur de Legend of Dragoon FR : la version française, le launcher, les titres HD et le nettoyage des cinématiques. Rien de tout cela n'existerait sans :

- **[Severed Chains](https://github.com/Legend-of-Dragoon-Modding/Severed-Chains)** : le moteur qui fait tourner le jeu sur PC, par Monoxide et la communauté Legend of Dragoon.
- **[LOD HD Player](https://github.com/daemon2007/LOD-HD-Player)** et sa [version chinoise](https://github.com/daemon2007/LOD-HD-Player-Chinese), par daemon2007 : les modèles HD, et la base de cette version.
- **qmqz** : le pack 4K.
- **dougnottdougie** : le premier travail sur les disques européens dans Severed Chains, dont viennent des adresses et l'ordre des caractères français.

Le détail est dans [CREDITS](CREDITS) et [THIRD_PARTY.md](THIRD_PARTY.md). Les README d'origine sont dans [docs/amont](docs/amont/README.md).

## Licence et code source

Le code est sous licence [AGPL-3.0](LICENSE). Les sources complètes de chaque version sont sur sa page de [téléchargement](https://github.com/Nicleox/LOD-HD-Player-FR/releases), dans « Source code (zip) ». Pour compiler ou participer, voir le [guide du développeur](docs/francais/developper.md).

The Legend of Dragoon appartient à Sony Interactive Entertainment. Ce projet de fans, gratuit, n'est lié ni à Sony, ni à Severed Chains, ni à daemon2007, ni à qmqz.
