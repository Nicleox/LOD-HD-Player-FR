# Images du launcher et du jeu

- `launcher/images/icone.ico` et `icone.png` : tête de dragon tracée par `icone.py` (Pillow). Pour les refaire : `python3 tools/french/images/icone.py launcher/images`.
- `launcher/images/fond.jpg` : illustration originale, générée avec un modèle d'images d'OpenAI (gpt-image-2) à partir d'une description écrite pour ce projet, puis enregistrée en JPEG. Aucune image du jeu ni d'une autre œuvre n'a servi de modèle. La description demandait un chevalier-dragon inventé et anonyme (casque fermé à cornes, ailes de braise, vu de dos), une lune gravée, un arbre géant et des îles flottantes, sans texte ni logo.
- Le titre de l'accueil (`TitreHaut` et `TitreBas` dans `launcher/Style.xaml`) : tracé par `titre.py` avec la police libre [Cinzel](https://github.com/NDISCOVER/Cinzel) (SIL Open Font License 1.1), qui n'est pas incluse. Ce n'est pas le logo du jeu.
- Les pierres des réglages (style `Esprit`) et les cadres sont dessinés pour ce launcher, sans image. Une couleur par partie : feu, eau, vent, foudre, lumière et terre.
- Les pictogrammes de `launcher/Style.xaml` sont dessinés à la main pour ce launcher.
- `src/main/resources/french/chapters` : les titres des quatre chapitres, en HD. Pour les refaire : `python3 tools/french/images/chapitres.py <fichiers extraits>/SECT/DRGN0.BIN`.
- `src/main/resources/french/menus` : neuf mots français pour les menus HD. Pour les refaire : `python3 tools/french/images/libelles.py`.
- `src/main/resources/menus/save-card-corner.png` : le coin coupé de la carte de sauvegarde pour les menus HD, que le module du pack 4K dessine troué. Pour le refaire : `python3 tools/french/images/coin.py`.
