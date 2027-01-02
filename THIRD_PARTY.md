# Player third-party source and notices

The packaged Player release contains the engine JAR and its pinned dependency classpath (89 bundled dependencies in `v0.2.1-beta`). Windows x64 Java 25 is separately supplied by the player.

- **Installed notices:** `runtime/notices` inside the installed Player folder carries upstream license and attribution texts and embedded third-party notices. Keep [LICENSE](LICENSE), [CREDITS](CREDITS), and `runtime/notices` with any copy.
- **SBOMs:** Deterministic CycloneDX 1.5 dependency inventories live under `tools/dependencies/` (`engine-runtime-sbom-v1.cdx.json`, `player-packaged-sbom-v1.cdx.json`, `studio-runtime-sbom-v1.cdx.json`, and `studio-packaged-sbom-v1.cdx.json`).
- **Corresponding source archives (`v0.1.6-beta` and later):** `v0.1.6-beta`, `v0.1.7-beta`, `v0.1.8-beta`, `v0.1.9-beta`, `v0.2.0-beta` and `v0.2.1-beta` on [Releases](https://github.com/daemon2007/LOD-HD-Player/releases) each attach the matching engine source archive (`LOD-HD-Player-<version>-engine-source.zip`) and the corresponding third-party source archive (`LOD-HD-Player-<version>-third-party-source.zip`, byte-identical across all six).

The historical `v0.1.0-beta` runtime dependency record remains available at the [`v0.1.0-beta` tag](https://github.com/daemon2007/LOD-HD-Player/blob/v0.1.0-beta/release-inputs/RUNTIME_DEPENDENCY_RECORD.json).

## FFmpeg source and relinking guidance

For FFmpeg use both the [Bytedeco 1.5.13 presets and build scripts](https://github.com/bytedeco/javacpp-presets/tree/1.5.13/ffmpeg) and the matching [FFmpeg release source](https://ffmpeg.org/releases/). Satisfy the source, notices, and replacement or relinking requirements applicable to the exact native build and linked components. [FFmpeg legal guidance](https://ffmpeg.org/legal.html)

## Chinese title menu

The words in `title_menu.png`, `title_menu-tw.png` and `title_languages.png` in `src/main/resources/chinese` were drawn with [Noto Serif SC Bold](https://github.com/notofonts/noto-cjk/tree/main/Serif), SIL Open Font License 1.1, by `tools/lang/title_menu_zh.py`. The font itself is not included.

## Chinese font

The characters in `src/main/resources/chinese/font.png` and `font-tw.png` were drawn with [LXGW WenKai GB Medium 1.530](https://github.com/lxgw/LxgwWenKaiGB) (落霞孤鹜文楷 GB), Copyright 2022-2026 LXGW and 2020 The Klee Project Authors, SIL Open Font License 1.1, by `tools/lang/chinese_font.py`. The pictures are under the same licence, which is in `src/main/resources/chinese/font-OFL.txt` and, in the Chinese Player, `runtime/notices/chinese-font-OFL.txt`. The TrueType font itself is not included. "LXGW" and "落霞孤鹜" are reserved font names and are only used here to say where the characters come from.

The numbers and labels in `src/main/resources/chinese/labels.png`, `labels-tw.png` and `digits.png` were drawn with both of these fonts, by `tools/lang/menu_labels.py`. The region names in `regions.png` and `regions-tw.png` were drawn with LXGW WenKai GB Medium by `tools/lang/region_names.py`, and the chapter titles in `titles-tw.png` with Noto Serif SC Bold by `tools/lang/chapter_titles.py`.

## Traditional Chinese conversion

`src/main/resources/chinese/traditional.tsv` was made from the dictionaries of [OpenCC 1.4.2](https://github.com/BYVoid/OpenCC) (`STCharacters.txt`, `STPhrases.txt`, `TWVariants.txt`), Copyright Carbo Kuo and the OpenCC contributors, Apache License 2.0, by `tools/lang/traditional_table.py`. It was changed: entries the game can't need were left out, only the first of several forms was kept, and Taiwan's variants were applied. The licence is in `src/main/resources/chinese/opencc-LICENSE.txt` and, in the Chinese Player, `runtime/notices/chinese-opencc-LICENSE.txt`.

## Local game-support prerequisites

The official game-support objects (`gfx/intro.mp4` and `patches/replacements/chester.tim`) are local prerequisites. Obtain them from [the official Severed Chains 3.0.0 distribution](https://github.com/Legend-of-Dragoon-Modding/Severed-Chains/releases/tag/release-3.0.0). Original PS1 resources and player saves are supplied locally.

## Version française

L'archive `LOD-FR-v<version>.zip` contient le launcher et le moteur de ce dépôt, rien d'autre. Le moteur est un seul JAR, sans ses bibliothèques : elles viennent du paquet LOD HD Player.

**Code source.** Les sources complètes de chaque version (moteur, launcher, scripts de construction) sont sur sa page de [téléchargement](https://github.com/Nicleox/LOD-HD-Player-FR/releases), dans « Source code (zip) », prises à l'étiquette de la version. Le fichier `META-INF/MANIFEST.MF` du JAR donne le commit exact.

**Repris tels quels de Severed Chains.** Le dépôt contient, comme ceux de [Severed Chains](https://github.com/Legend-of-Dragoon-Modding/Severed-Chains) et de LOD HD Player, `gfx/intro.mp4` (leur vidéo d'ouverture) et `patches/replacements/chester.tim` (une petite texture corrigée). L'archive `LOD-FR-v<version>.zip` ne les contient pas : le launcher les prend dans la version officielle de Severed Chains.

**Dessiné avec des polices libres**, qui ne sont pas incluses :

- `src/main/resources/french/title_menu.png`, les mots du menu titre : [Noto Serif Regular](https://github.com/notofonts/latin-greek-cyrillic), SIL Open Font License 1.1, par `tools/lang/title_menu_fr.py`. Les icônes de la dernière ligne viennent de `gfx/ui/title_menu.png` (Severed Chains).
- `launcher/titres`, les noms des régions : [Liberation Serif Bold Italic 2.1.5](https://github.com/liberationfonts/liberation-fonts), © 2010 Google Corporation, © 2012 Red Hat, Inc., SIL Open Font License 1.1, par `tools/french/titres.py`.
- `src/main/resources/french/chapters`, les titres des chapitres, et `src/main/resources/french/menus/labels.png`, neuf mots des menus HD : Liberation Serif Regular 2.1.5, mêmes auteurs et même licence, par `tools/french/images/chapitres.py` et `libelles.py`. Les images des disques ont servi à mesurer la place des lettres, rien n'en est copié.
- Le titre dessiné dans `launcher/Style.xaml` : [Cinzel](https://github.com/NDISCOVER/Cinzel), © 2020 The Cinzel Project Authors, SIL Open Font License 1.1, par `tools/french/images/titre.py`.

**Modèles HD de cette version.** Huit modèles de personnages (`src/main/resources/legend/game/npc/sculptures`), le dragon de la première forêt, les oiseaux, les feuilles et deux épées (`src/main/resources/legend/game/tmd/rigid`) ont été sculptés et peints pour ce projet, sous la même licence que lui. Les disques ont servi à mesurer les tailles, les articulations et les couleurs moyennes : aucun maillage ni aucune image n'en est copié, ni du pack 4K, ni d'un autre projet. Les personnages eux-mêmes appartiennent à Sony Interactive Entertainment.

**Images du launcher.** L'icône est tracée par `tools/french/images/icone.py`. Le fond `launcher/images/fond.jpg` a été généré avec un modèle d'images d'OpenAI à partir d'une description écrite pour ce projet, sans image du jeu ni d'une autre œuvre comme modèle. Détail : `tools/french/images/LISEZ-MOI.md`.

**Images de la page du projet** (`docs/francais/images`). La bannière reprend le fond et le titre du launcher. Les vues du jeu sont des captures du moteur en marche, d'origine ou avec le pack 4K de qmqz et les modèles HD de daemon2007. The Legend of Dragoon et ses images appartiennent à Sony Interactive Entertainment. Aucune n'est dans l'archive `LOD-FR-v<version>.zip`.

**Téléchargé par le launcher**, depuis la page de chaque auteur, jamais inclus ici :

| Composant | Quand | Licence |
|---|---|---|
| [Java Eclipse Temurin](https://adoptium.net/) | à l'installation | GPL 2 avec exception Classpath, textes dans son dossier `legal` |
| [LOD HD Player](https://github.com/daemon2007/LOD-HD-Player), de daemon2007 : modèles HD et bibliothèques | à l'installation | AGPL-3.0, avis dans `runtime/notices` ; sources du moteur et des bibliothèques jointes à [ses versions](https://github.com/daemon2007/LOD-HD-Player/releases) |
| [Severed Chains 3.0.0](https://github.com/Legend-of-Dragoon-Modding/Severed-Chains/releases/tag/release-3.0.0) | à l'installation | AGPL-3.0 |
| [Pack 4K](https://drive.google.com/drive/folders/1CxU0UhbBCANn4AnsIKWYmYQwGX2cTgZl), de qmqz | si tu le choisis | droits de qmqz |
| [Cinématiques HD](https://github.com/Nicleox/LOD-FR-Cinematiques), améliorées par Nicleox avec SeedVR2, dans un dépôt à part | si tu les télécharges | vidéos de Sony Interactive Entertainment. Chiffrées, elles s'ouvrent seulement avec tes disques |
| [SeedVR2](https://github.com/ByteDance-Seed/SeedVR), de ByteDance, avec l'[outil de numz](https://github.com/numz/ComfyUI-SeedVR2_VideoUpscaler) | si tu fais les cinématiques sur ton PC | Apache 2.0 |
| [uv](https://github.com/astral-sh/uv), d'Astral, puis Python et les paquets listés dans `launcher/cinematiques/outils.json` | si tu fais les cinématiques sur ton PC | uv : Apache 2.0 ou MIT ; les autres : la licence de chacun |
