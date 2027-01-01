# Les écrans à dessiner pour se relire et pour le README. Toutes les données sont inventées.
# Demande noyau/Commun.ps1 et FenetreLogique.ps1. Utilisé par Fenetre.ps1 -Capture et par les tests.

function New-EtatFactice([hashtable]$Change = @{}) {
  $e = @{
    installe = $true; versions = @{ moteur = '0.1.0-beta'; hd = '0.3.2-beta'; java = '25.0.5.1+2'; severed = '3.0.0'; pack4k = '1816' }; precedent = $null; disques = $true
    pack4k = @{ present = $true; complet = $true; groupes = @() }; videos = @('DEMOH', 'OPENH', 'WAR1H'); videosPossibles = @{ ok = $true; raison = '' }; videosPretes = @{ disponible = $false; octets = 0; videos = @() }
    reglages = @{ schema = 1; mode = 'hd'; formesRondes = $true; effetsHD = $true; pack4k = @{ actif = $true; groupes = @('decors', 'arenes', 'monde', 'terrain', 'reperes', 'personnages', 'menus', 'combats', 'sorts', 'boss', 'ecran', 'titre') }; videosHD = $true; chercherMaj = $true }; avertissements = @()
  }
  foreach ($c in $Change.Keys) { $e[$c] = $Change[$c] }
  # Le même objet que celui lu dans un suivi.
  return ConvertFrom-Json (ConvertTo-Json -InputObject $e -Depth 12)
}
function Get-NomsVideos { return @($script:Videos | ForEach-Object { $_.Noms }) }
# Le pack des vidéos déjà faites, publié. $Faites : celles que le joueur a déjà.
function New-PretesFactices([string[]]$Faites = @()) {
  $v = @(Get-NomsVideos | Where-Object { $Faites -notcontains $_ } | ForEach-Object { @{ nom = $_; octets = [long]150e6 } })
  return @{ disponible = $true; octets = [long]150e6 * $v.Count; videos = $v }
}
function New-ComposantsFactices([hashtable]$Etats) {
  $c = @(
    @{ id = 'moteur'; nom = 'Jeu en français'; installee = '0.1.0-beta'; disponible = '0.2.0-beta'; octets = 13421772; nouveautes = @('Les noms des objets rares tiennent dans leur cadre.', 'Correction d''un arrêt du jeu en entrant dans la dernière ville du disque 3, quand un ami rejoint l''équipe juste avant.'); page = 'https://github.com/Nicleox/LOD-HD-Player-FR/releases' }
    @{ id = 'hd'; nom = 'Modèles HD'; installee = '0.3.2-beta'; disponible = '0.3.3-beta'; octets = 1146026681; nouveautes = @('Douze nouveaux ennemis en haute définition.'); page = 'https://github.com/daemon2007/LOD-HD-Player' }
    @{ id = 'pack4k'; nom = 'Décors 4K'; installee = '1816'; disponible = '1822'; octets = 734003200; nouveautes = @('Nouveaux décors pour deux villes.'); page = 'https://drive.google.com/drive/folders/exemple' }
    @{ id = 'java'; nom = 'Java'; installee = '25.0.5.1+2'; disponible = '25.0.5.1+2'; octets = 0; nouveautes = @(); page = 'https://adoptium.net/' }
    @{ id = 'severed'; nom = 'Severed Chains'; installee = '3.0.0'; disponible = '3.1.0'; octets = 131446655; nouveautes = @('Nouveau menu de réglages.', 'Meilleure prise en charge des manettes.'); page = 'https://legendofdragoon.org/projects/severed-chains/' }
  )
  foreach ($x in $c) { $x.etat = $(if ($Etats.ContainsKey($x.id)) { $Etats[$x.id] } else { 'a-jour' }); if ($x.etat -eq 'a-jour') { $x.disponible = $x.installee; $x.octets = 0; $x.nouveautes = @() } }
  return @((ConvertFrom-Json (ConvertTo-Json -InputObject @{ c = $c } -Depth 8)).c)
}
function New-DisquesFactices([int[]]$Numeros, $Problemes = @()) {
  return ConvertFrom-Json (ConvertTo-Json -Depth 6 -InputObject @{ disques = @($Numeros | ForEach-Object { @{ numero = $_; volume = "SCES_$($_ - 1)3044"; chemin = "D:\Mes jeux\L'été\Legend of Dragoon (France) (Disc $_).bin" } }); manquants = @(1..4 | Where-Object { $Numeros -notcontains $_ }); problemes = @($Problemes) })
}
function New-ModeleFactice([string]$Page, $Etat = (New-EtatFactice)) { $m = New-Modele; Set-Etat $m $Etat; $m.Page = $Page; $m.PlaceLibre = [long]412e9; $m.Version = '0.1.0-beta'; return $m }
function Add-TacheFactice($M, [string]$Action, [string]$Suivi) {
  $t = (Add-Tache $M $Action @{}).Valeur
  foreach ($l in $Suivi.Split("`n")) { if ($l.Trim()) { [void](Receive-Evenement $M $t (ConvertFrom-Json $l)) } }
  return $t
}

function Get-Scenes {
  $scenes = New-Object System.Collections.ArrayList
  $ajoute = { param($nom, $modele, $largeur = 1180, $hauteur = 740, $echelle = 1, $bas = $false) [void]$scenes.Add(@{ Nom = $nom; Modele = $modele; Largeur = $largeur; Hauteur = $hauteur; Echelle = $echelle; Bas = $bas }) }
  $rien = @{ installe = $false; versions = $null; disques = $false; pack4k = @{ present = $false; complet = $false; groupes = @() }; videos = @() }
  $avance = @"
{"type":"etape","id":"hd","titre":"Modèles HD","n":3,"sur":7}
{"type":"progres","id":"hd","fait":742391808,"total":1146026681,"unite":"octets","debit":18769510,"reste":22}
"@

  $m = New-Modele; $m.Version = '0.1.0-beta'; & $ajoute '01-chargement' $m
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); & $ajoute '02-disques-debut' $m
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Dossier = "D:\Mes jeux\L'été\Legend of Dragoon"; [void](Add-Tache $m 'chercher-disques'); & $ajoute '03-disques-recherche' $m
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Dossier = "D:\Mes jeux\L'été\Legend of Dragoon"; $m.Disques = New-DisquesFactices 1, 2, 3, 4; & $ajoute '04-disques-reconnus' $m
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Dossier = 'C:\Utilisateurs\Exemple\OneDrive\Jeux\Legend of Dragoon'; $m.Disques = New-DisquesFactices 1, 2, 3, 4; foreach ($d in $m.Disques.disques) { $d | Add-Member -NotePropertyName copie -NotePropertyValue ($d.numero -ne 4) }; & $ajoute '04b-disques-onedrive' $m
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Dossier = 'C:\Utilisateurs\Exemple\Documents\Sauvegarde de mon vieil ordinateur portable\Jeux PlayStation\Copies de mes disques\Legend of Dragoon, version française complète'
  $m.Disques = New-DisquesFactices @() @(
    @{ chemin = 'D:\a\Legend of Dragoon (USA) (Disc 1).bin'; texte = 'Legend of Dragoon (USA) (Disc 1).bin est le disque 1 de la version américaine. Il faut la version française (SCES_030.44).' }
    @{ chemin = 'D:\a\The Legend of Dragoon - Disque numéro 2 - copie faite avec un très vieux graveur en janvier 2003 (essai 4).bin'; texte = 'The Legend of Dragoon - Disque numéro 2 - copie faite avec un très vieux graveur en janvier 2003 (essai 4).bin est bien le disque 2, mais le fichier est incomplet. Copie-le de nouveau.' }
    @{ chemin = 'D:\a\LOD3.iso'; texte = 'LOD3.iso est bien le disque 3, mais dans un format réduit de 2048 octets par secteur (souvent .iso). Il faut une image brute .bin ou .img. Refais la copie du disque au format BIN/CUE.' }
    @{ chemin = 'D:\a\LOD4.bin'; texte = "LOD4.bin est dans OneDrive et n'a pas pu être téléchargé. Ouvre OneDrive et vérifie ta connexion, puis réessaie. Tu peux aussi copier tes 4 images dans un dossier normal, par exemple C:\Jeux\Disques." })
  & $ajoute '05-disques-refuses' $m; & $ajoute '05b-disques-refuses-bas' $m 1180 740 1 $true; & $ajoute '05c-disques-refuses-200' $m 900 480 2
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Reprise = @{}; & $ajoute '06-disques-reprise' $m
  $m = New-ModeleFactice 'options' (New-EtatFactice $rien); $m.Disques = New-DisquesFactices 1, 2, 3, 4; $m.Option4K = $true; & $ajoute '07-options' $m
  $m = New-ModeleFactice 'options' (New-EtatFactice $rien); $m.Disques = New-DisquesFactices 1, 2, 3, 4; $m.Option4K = $true; $m.PlaceLibre = [long]19e9; & $ajoute '08-options-place' $m; & $ajoute '08b-options-place-200' $m 900 480 2
  $m = New-ModeleFactice 'installation' (New-EtatFactice $rien); [void](Add-TacheFactice $m 'installer' $avance); & $ajoute '09-installation' $m; & $ajoute '09b-installation-200' $m 900 480 2
  $m = New-ModeleFactice 'installation' (New-EtatFactice $rien); [void](Add-TacheFactice $m 'installer' '{"type":"etape","id":"disques","titre":"Lecture de tes 4 disques","n":4,"sur":7}
{"type":"info","texte":"Lecture des 4 disques. La barre ne bougera que plus tard, à l''écriture des fichiers."}
{"type":"attention","texte":"Le dossier provisoire disques.tmp n''a pas pu être effacé. Il le sera à la prochaine installation."}
{"type":"progres","id":"disques","fait":0,"total":111000,"unite":"elements","debit":0,"reste":null}'); & $ajoute '10-installation-inconnu' $m
  $m = New-ModeleFactice 'installation' (New-EtatFactice $rien); [void](Add-TacheFactice $m 'installer' $avance); $t = Get-Travail $m; [void]$m.Taches.Remove($t); $m.ErreurInstallation = @{ Tache = $t; Annule = $false; Texte = 'Le téléchargement de LOD-HD-Player-v0.3.2-beta-win64.zip a échoué : le serveur ne répond plus.'; Aide = 'Vérifie ta connexion, puis recommence. Le téléchargement reprendra où il en était.' }; & $ajoute '11-installation-erreur' $m
  $m = New-ModeleFactice 'installation' (New-EtatFactice $rien); $m.ErreurInstallation = @{ Annule = $true; Texte = ''; Aide = '' }; & $ajoute '12-installation-pause' $m

  $m = New-ModeleFactice 'accueil'; & $ajoute '20-accueil' $m
  & $ajoute '20b-accueil-1366x728' $m 1366 728; & $ajoute '20c-accueil-150' $m 1180 640 1.5; & $ajoute '20d-accueil-200' $m 900 480 2; & $ajoute '20f-accueil-200-bas' $m 900 480 2 $true; & $ajoute '20e-accueil-large' $m 1920 1040
  $m = New-ModeleFactice 'accueil'; $m.Composants = New-ComposantsFactices @{ moteur = 'disponible'; hd = 'disponible'; pack4k = 'disponible' }; & $ajoute '21-accueil-maj' $m
  $m = New-ModeleFactice 'accueil' (New-EtatFactice @{ pack4k = @{ present = $false; complet = $false; groupes = @() }; videos = @() }); $m.Reglages.mode = 'origine'; $m.Reglages.effetsHD = $false; $m.Avis = 'Le jeu est installé. Bon voyage !'; & $ajoute '22-accueil-sans-options' $m
  $m = New-ModeleFactice 'accueil'; $t = Add-TacheFactice $m 'jouer' '{"type":"jeu","pid":4242}'; & $ajoute '23-accueil-ouverture' $m
  $m = New-ModeleFactice 'accueil'; $t = Add-TacheFactice $m 'jouer' '{"type":"jeu","pid":4242}'; $t.Reduit = $true; & $ajoute '23b-accueil-en-jeu' $m
  $m = New-ModeleFactice 'accueil'; $t = Add-TacheFactice $m 'jouer' '{"type":"erreur","code":"jeu","texte":"Le jeu s''est arrêté à cause d''une erreur.","aide":"Journal : C:\\LOD-FR\\journaux\\jeu-1.log"}'; [void](Complete-Tache $m $t); $m.Taches.Clear(); & $ajoute '24-accueil-arret-anormal' $m
  $m = New-ModeleFactice 'accueil'; $m.Volet = $true; $m.Reglages.pack4k.groupes = @('decors', 'arenes', 'monde', 'sorts'); & $ajoute '25-volet-groupes' $m; & $ajoute '25b-volet-groupes-200' $m 900 480 2
  $m = New-ModeleFactice 'accueil' (New-EtatFactice @{ pack4k = @{ present = $false; complet = $false; groupes = @() } }); [void](Add-TacheFactice $m 'pack4k' '{"type":"etape","id":"pack4k","titre":"Pack 4K","n":2,"sur":3}
{"type":"progres","id":"pack4k","fait":5368709120,"total":14580631210,"unite":"octets","debit":9122611,"reste":1010}'); & $ajoute '26-accueil-tache' $m
  $m = New-ModeleFactice 'accueil' (New-EtatFactice @{ videos = @(); videosPretes = (New-PretesFactices) }); & $ajoute '27-accueil-cinematiques-pretes' $m

  $m = New-ModeleFactice 'maj' (New-EtatFactice @{ precedent = @{ moteur = '0.0.9-beta'; hd = '0.3.1-beta' } }); $m.Composants = New-ComposantsFactices @{ moteur = 'disponible'; hd = 'disponible'; pack4k = 'disponible'; severed = 'non-testee' }; & $ajoute '30-maj' $m; & $ajoute '30b-maj-bas' $m 1180 740 1 $true; & $ajoute '30c-maj-200' $m 900 480 2
  $m = New-ModeleFactice 'maj'; $m.Composants = New-ComposantsFactices @{}; & $ajoute '31-maj-a-jour' $m
  $m = New-ModeleFactice 'maj'; $m.ErreurMaj = 'Les mises à jour n''ont pas pu être cherchées. Vérifie ta connexion, puis réessaie.'; & $ajoute '32-maj-erreur' $m
  $m = New-ModeleFactice 'maj' (New-EtatFactice @{ precedent = @{ moteur = '0.0.9-beta' } }); $m.Composants = New-ComposantsFactices @{}; [void](Invoke-Action $m 'revenir'); & $ajoute '33-maj-revenir' $m
  $m = New-ModeleFactice 'maj'; $t = Add-TacheFactice $m 'mettre-a-jour' '{"type":"fichier-requis","id":"pack4k","texte":"Refusé.","url":"https://drive.google.com/","nom":"pack.zip","octets":17373067734}'; $t.Fin = [pscustomobject]@{ type = 'fin'; ok = $true; resultat = (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @() } }) }; [void](Complete-Tache $m $t); $m.Taches.Clear(); & $ajoute '34-maj-pack-refuse' $m

  $m = New-ModeleFactice 'pack4k'; & $ajoute '40-pack4k' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $false; complet = $false; groupes = @() } }); & $ajoute '41-pack4k-absent' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @() } }); & $ajoute '42-pack4k-incomplet' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @('decors'); nouveaux = @('menus', 'combats') } }); & $ajoute '42b-pack4k-nouveau' $m
  $m = New-ModeleFactice 'accueil' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @('decors'); nouveaux = @('menus', 'combats') } }); & $ajoute '42c-accueil-4k-nouveau' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $false; complet = $false; groupes = @() } }); $t = Add-TacheFactice $m 'pack4k' '{"type":"fichier-requis","id":"pack4k","texte":"Refusé.","url":"https://drive.google.com/","nom":"Legend of Dragoon HD - Severed Chains 1816.zip","octets":17373067734}
{"type":"erreur","code":"fichier-requis","texte":"Refusé.","aide":""}'; [void](Complete-Tache $m $t); & $ajoute '43-pack4k-fichier' $m; & $ajoute '43b-pack4k-fichier-200' $m 900 480 2
  $m = New-ModeleFactice 'pack4k'; [void](Invoke-Action $m 'pack4k-retirer'); & $ajoute '44-pack4k-retirer' $m

  $m = New-ModeleFactice 'cine'; & $ajoute '50-cinematiques' $m
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPossibles = @{ ok = $false; raison = 'Il faut une carte graphique NVIDIA avec au moins 16 Go de mémoire.' }; videos = @() }); & $ajoute '51-cinematiques-impossible' $m
  $m = New-ModeleFactice 'cine'; [void](Add-TacheFactice $m 'cinematiques' '{"type":"etape","id":"cinematiques","titre":"Cinématique 4, CD 1","n":1,"sur":15}
{"type":"progres","id":"cinematiques","fait":212,"total":22363,"unite":"elements","debit":0.4,"reste":54800}'); & $ajoute '52-cinematiques-en-cours' $m
  $sansCarte = @{ videosPossibles = @{ ok = $false; raison = 'Il faut une carte graphique NVIDIA avec au moins 16 Go de mémoire.' }; videos = @(); videosPretes = (New-PretesFactices) }
  $m = New-ModeleFactice 'cine' (New-EtatFactice $sansCarte); & $ajoute '53-cinematiques-pretes' $m; & $ajoute '53b-cinematiques-pretes-200' $m 900 480 2
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPretes = (New-PretesFactices 'DEMOH', 'OPENH', 'WAR1H') }); & $ajoute '54-cinematiques-pretes-et-carte' $m
  $m = New-ModeleFactice 'cine' (New-EtatFactice $sansCarte); [void](Add-TacheFactice $m 'cinematiques-telecharger' '{"type":"etape","id":"cinematiques-telecharger","titre":"Cinématique 4, CD 1","n":4,"sur":18}
{"type":"progres","id":"cinematiques-telecharger","fait":62000000,"total":150000000,"unite":"octets","debit":9122611,"reste":10}'); & $ajoute '55-cinematiques-pretes-en-cours' $m
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPossibles = $sansCarte.videosPossibles; videos = @(Get-NomsVideos); videosPretes = (New-PretesFactices (Get-NomsVideos)) }); & $ajoute '56-cinematiques-toutes-pretes' $m
  $m = New-ModeleFactice 'cine' (New-EtatFactice $sansCarte); $t = Add-TacheFactice $m 'cinematiques-telecharger' '{"type":"fin","ok":true,"resultat":{"faites":["DEMOH"],"echecs":[{"nom":"TVRH","texte":"cette vidéo ne s''ouvre pas avec tes disques. Ils sont d''une autre édition, ou leur copie est abîmée. Si tu peux, copie de nouveau le CD 2, puis installe le jeu dans un nouveau dossier."},{"nom":"GOAST","texte":"Le fichier GOAST.lodv est arrivé abîmé. Il a été effacé. Recommence le téléchargement."}]}}'; [void](Complete-Tache $m $t); $m.Taches.Clear(); & $ajoute '57-cinematiques-pretes-manque' $m

  $m = New-ModeleFactice 'outils'; & $ajoute '60-outils' $m; & $ajoute '60b-outils-200' $m 900 480 2
  $m = New-ModeleFactice 'outils'; $t = Add-TacheFactice $m 'verifier' '{"type":"fin","ok":true,"resultat":{"problemes":["Fichiers absents ou abîmés dans Java : 2, par exemple bin/java.exe.","Pack 4K, partie « Lieux et villes » : fichiers manquants ou abîmés (3)."],"repares":["Réinstallé : Java."]}}'; [void](Complete-Tache $m $t); $m.Taches.Clear(); & $ajoute '61-outils-repare' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @() } }); [void](Add-TacheFactice $m 'pack4k' '{"type":"etape","id":"pack4k","titre":"Contrôle","n":2,"sur":3}'); [void](Invoke-Action $m 'fermer'); & $ajoute '62-fermer' $m
  return $scenes.ToArray()
}
