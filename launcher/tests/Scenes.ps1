# Les écrans à dessiner pour se relire et pour le README. Toutes les données sont inventées.
# Demande noyau/Commun.ps1 et FenetreLogique.ps1. Utilisé par Fenetre.ps1 -Capture et par les tests.

function New-EtatFactice([hashtable]$Change = @{}) {
  $e = @{
    installe = $true; versions = @{ moteur = '0.1.0-beta'; hd = '0.3.2-beta'; java = '25.0.5.1+2'; severed = '3.0.0'; pack4k = '1816' }; precedent = $null; disques = $true
    pack4k = @{ present = $true; complet = $true; groupes = @() }; videos = @('DEMOH', 'OPENH', 'WAR1H'); videosPossibles = @{ ok = $true; raison = '' }
    reglages = @{ schema = 1; mode = 'hd'; effetsHD = $true; pack4k = @{ actif = $true; groupes = @('decors', 'arenes', 'monde', 'terrain', 'reperes', 'sorts', 'boss', 'ecran', 'titre') }; videosHD = $true; chercherMaj = $true }; avertissements = @()
  }
  foreach ($c in $Change.Keys) { $e[$c] = $Change[$c] }
  # Le même objet que celui lu dans un suivi.
  return ConvertFrom-Json (ConvertTo-Json -InputObject $e -Depth 12)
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
function New-ModeleFactice([string]$Page, $Etat = (New-EtatFactice)) { $m = New-Modele; Set-Etat $m $Etat; $m.Page = $Page; $m.PlaceLibre = [long]412GB; return $m }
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
{"type":"etape","id":"hd","titre":"Modèles HD","n":4,"sur":7}
{"type":"info","texte":"Java 25 est prêt."}
{"type":"info","texte":"Severed Chains 3.0.0 est prêt."}
{"type":"progres","id":"hd","fait":742391808,"total":1146026681,"unite":"octets","debit":18769510,"reste":22}
"@

  & $ajoute '01-chargement' (New-Modele)
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); & $ajoute '02-disques-debut' $m
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Dossier = "D:\Mes jeux\L'été\Legend of Dragoon"; [void](Add-Tache $m 'chercher-disques'); & $ajoute '03-disques-recherche' $m
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Dossier = "D:\Mes jeux\L'été\Legend of Dragoon"; $m.Disques = New-DisquesFactices 1, 2, 3, 4; & $ajoute '04-disques-reconnus' $m
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Dossier = 'C:\Utilisateurs\Exemple\Documents\Sauvegarde de mon vieil ordinateur portable\Jeux PlayStation\Copies de mes disques\Legend of Dragoon, version française complète'
  $m.Disques = New-DisquesFactices @() @(
    @{ chemin = 'D:\a\Legend of Dragoon (USA) (Disc 1).bin'; texte = 'C''est la version américaine. Il faut la version française, code SCES-03044.' }
    @{ chemin = 'D:\a\The Legend of Dragoon - Disque numéro 2 - copie faite avec un très vieux graveur en janvier 2003 (essai 4).bin'; texte = 'La copie est incomplète : il manque 312 Mo. Refais la copie de ce disque.' }
    @{ chemin = 'D:\a\LOD3.img'; texte = 'Ce fichier est abîmé. Nettoie le disque puis recommence la copie.' }
    @{ chemin = 'D:\a\LOD4.7z'; texte = 'Ce fichier est compressé. Décompresse-le, puis choisis à nouveau le dossier.' })
  & $ajoute '05-disques-refuses' $m; & $ajoute '05b-disques-refuses-bas' $m 1180 740 1 $true; & $ajoute '05c-disques-refuses-200' $m 900 480 2
  $m = New-ModeleFactice 'disques' (New-EtatFactice $rien); $m.Reprise = @{}; & $ajoute '06-disques-reprise' $m
  $m = New-ModeleFactice 'options' (New-EtatFactice $rien); $m.Disques = New-DisquesFactices 1, 2, 3, 4; $m.Option4K = $true; & $ajoute '07-options' $m
  $m = New-ModeleFactice 'options' (New-EtatFactice $rien); $m.Disques = New-DisquesFactices 1, 2, 3, 4; $m.Option4K = $true; $m.PlaceLibre = [long]23GB; & $ajoute '08-options-place' $m; & $ajoute '08b-options-place-200' $m 900 480 2
  $m = New-ModeleFactice 'installation' (New-EtatFactice $rien); [void](Add-TacheFactice $m 'installer' $avance); & $ajoute '09-installation' $m; & $ajoute '09b-installation-200' $m 900 480 2
  $m = New-ModeleFactice 'installation' (New-EtatFactice $rien); [void](Add-TacheFactice $m 'installer' '{"type":"etape","id":"disques","titre":"Lecture de tes 4 disques, avec la vérification de chaque fichier du jeu","n":6,"sur":7}'); & $ajoute '10-installation-inconnu' $m
  $m = New-ModeleFactice 'installation' (New-EtatFactice $rien); $m.ErreurInstallation = @{ Annule = $false; Texte = 'Le téléchargement de LOD-HD-Player-v0.3.2-beta-win64.zip a échoué : le serveur ne répond plus.'; Aide = 'Vérifie ta connexion, puis recommence. Le téléchargement reprendra où il en était.' }; & $ajoute '11-installation-erreur' $m
  $m = New-ModeleFactice 'installation' (New-EtatFactice $rien); $m.ErreurInstallation = @{ Annule = $true; Texte = ''; Aide = '' }; & $ajoute '12-installation-pause' $m

  $m = New-ModeleFactice 'accueil'; & $ajoute '20-accueil' $m
  & $ajoute '20b-accueil-1366x728' $m 1366 728; & $ajoute '20c-accueil-150' $m 1180 640 1.5; & $ajoute '20d-accueil-200' $m 900 480 2; & $ajoute '20e-accueil-large' $m 1920 1040
  $m = New-ModeleFactice 'accueil'; $m.Composants = New-ComposantsFactices @{ moteur = 'disponible'; hd = 'disponible'; pack4k = 'disponible' }; & $ajoute '21-accueil-maj' $m
  $m = New-ModeleFactice 'accueil' (New-EtatFactice @{ pack4k = @{ present = $false; complet = $false; groupes = @() }; videos = @() }); $m.Reglages.mode = 'origine'; $m.Reglages.effetsHD = $false; $m.Avis = 'C''est installé. Bon voyage !'; & $ajoute '22-accueil-sans-options' $m
  $m = New-ModeleFactice 'accueil'; [void](Add-TacheFactice $m 'jouer' '{"type":"jeu","pid":4242}'); & $ajoute '23-accueil-en-jeu' $m
  $m = New-ModeleFactice 'accueil'; $t = Add-TacheFactice $m 'jouer' '{"type":"fin","ok":true,"resultat":{"code":-1073741819}}'; [void](Complete-Tache $m $t); $m.Taches.Clear(); & $ajoute '24-accueil-arret-anormal' $m
  $m = New-ModeleFactice 'accueil'; $m.Volet = $true; $m.Reglages.pack4k.groupes = @('decors', 'arenes', 'monde', 'sorts'); & $ajoute '25-volet-groupes' $m; & $ajoute '25b-volet-groupes-200' $m 900 480 2
  $m = New-ModeleFactice 'accueil'; [void](Add-TacheFactice $m 'pack4k' '{"type":"etape","id":"pack4k","titre":"Téléchargement","n":1,"sur":3}
{"type":"progres","id":"pack4k","fait":5368709120,"total":17373067734,"unite":"octets","debit":9122611,"reste":4980}'); & $ajoute '26-accueil-tache' $m

  $m = New-ModeleFactice 'maj' (New-EtatFactice @{ precedent = @{ moteur = '0.0.9-beta'; hd = '0.3.1-beta' } }); $m.Composants = New-ComposantsFactices @{ moteur = 'disponible'; hd = 'disponible'; pack4k = 'disponible'; severed = 'non-testee' }; & $ajoute '30-maj' $m; & $ajoute '30b-maj-bas' $m 1180 740 1 $true; & $ajoute '30c-maj-200' $m 900 480 2
  $m = New-ModeleFactice 'maj'; $m.Composants = New-ComposantsFactices @{}; & $ajoute '31-maj-a-jour' $m
  $m = New-ModeleFactice 'maj'; $m.ErreurMaj = 'Pas de connexion à Internet.'; & $ajoute '32-maj-erreur' $m
  $m = New-ModeleFactice 'maj' (New-EtatFactice @{ precedent = @{ moteur = '0.0.9-beta' } }); $m.Composants = New-ComposantsFactices @{}; [void](Invoke-Action $m 'revenir'); & $ajoute '33-maj-revenir' $m

  $m = New-ModeleFactice 'pack4k'; & $ajoute '40-pack4k' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $false; complet = $false; groupes = @() } }); & $ajoute '41-pack4k-absent' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @() } }); & $ajoute '42-pack4k-incomplet' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $false; complet = $false; groupes = @() } }); $t = Add-TacheFactice $m 'pack4k' '{"type":"fichier-requis","id":"pack4k","texte":"Refusé.","url":"https://drive.google.com/","nom":"Legend of Dragoon HD - Severed Chains 1816.zip","octets":17373067734}
{"type":"erreur","code":"fichier-requis","texte":"Refusé.","aide":""}'; [void](Complete-Tache $m $t); & $ajoute '43-pack4k-fichier' $m; & $ajoute '43b-pack4k-fichier-200' $m 900 480 2
  $m = New-ModeleFactice 'pack4k'; [void](Invoke-Action $m 'pack4k-retirer'); & $ajoute '44-pack4k-retirer' $m

  $m = New-ModeleFactice 'cine'; & $ajoute '50-cinematiques' $m
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPossibles = @{ ok = $false; raison = 'Il faut une carte graphique NVIDIA avec au moins 12 Go de mémoire. Ici : Intel(R) Iris(R) Xe Graphics.' }; videos = @() }); & $ajoute '51-cinematiques-impossible' $m
  $m = New-ModeleFactice 'cine'; [void](Add-TacheFactice $m 'cinematiques' '{"type":"etape","id":"DEMO2","titre":"Vidéo DEMO2","n":1,"sur":15}
{"type":"progres","id":"DEMO2","fait":812,"total":2190,"unite":"elements","debit":0,"reste":9400}'); & $ajoute '52-cinematiques-en-cours' $m

  $m = New-ModeleFactice 'outils'; & $ajoute '60-outils' $m; & $ajoute '60b-outils-200' $m 900 480 2
  $m = New-ModeleFactice 'outils'; $t = Add-TacheFactice $m 'verifier' '{"type":"fin","ok":true,"resultat":{"problemes":["Un décor 4K est abîmé et manque dans le pack : Disc1-4K/region_12_porte_nord_de_la_ville_0042.png"],"repares":["moteur/0.1.0-beta/lod-fr.jar","java/25.0.5.1+2/bin/java.exe"]}}'; [void](Complete-Tache $m $t); $m.Taches.Clear(); & $ajoute '61-outils-repare' $m
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @() } }); [void](Add-TacheFactice $m 'pack4k' '{"type":"etape","id":"pack4k","titre":"Contrôle","n":2,"sur":3}'); [void](Invoke-Action $m 'fermer'); & $ajoute '62-fermer' $m
  return $scenes.ToArray()
}
