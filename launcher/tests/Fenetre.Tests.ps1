$dossierLauncher = [IO.Path]::GetDirectoryName($PSScriptRoot)
. ([IO.Path]::Combine($dossierLauncher, 'FenetreLogique.ps1'))
. ([IO.Path]::Combine($PSScriptRoot, 'Scenes.ps1'))

# Une racine d'essai où Tache.ps1 est la fausse tâche. $Suivis : action -> lignes à jouer.
function New-RacineEssai([string]$D, [hashtable]$Suivis) {
  $c = Get-Chemins $D
  New-Dossier ([IO.Path]::Combine($c.Launcher, 'noyau')); New-Dossier ([IO.Path]::Combine($D, 'scenario'))
  [IO.File]::Copy([IO.Path]::Combine($PSScriptRoot, 'fausse-tache.ps1'), [IO.Path]::Combine($c.Launcher, 'Tache.ps1'))
  [IO.File]::Copy([IO.Path]::Combine($dossierLauncher, 'noyau', 'Commun.ps1'), [IO.Path]::Combine($c.Launcher, 'noyau', 'Commun.ps1'))
  foreach ($a in $Suivis.Keys) { [IO.File]::WriteAllText([IO.Path]::Combine($D, 'scenario', $a + '.jsonl'), $Suivis[$a]) }
  return $c
}
# Joue la boucle de la fenêtre jusqu'à ce que plus rien ne tourne. Rend les types d'effets vus, hors tâches.
function Wait-Taches($C, $M, $Effets, [scriptblock]$Pendant = $null) {
  $vus = New-Object System.Collections.ArrayList; $file = @($Effets); $limite = [DateTime]::UtcNow.AddSeconds(90)
  while ($true) {
    foreach ($e in $file) { if (!$e) { continue }; if ($e.Type -eq 'tache') { Start-TacheFenetre $C $e.Valeur } elseif ($e.Type -eq 'annuler') { Request-Annulation $e.Valeur } else { [void]$vus.Add($e.Type) } }
    if (!$M.Taches.Count) { return , [object[]]$vus.ToArray() }
    if ([DateTime]::UtcNow -gt $limite) { throw 'la tâche ne finit pas' }
    Start-Sleep -Milliseconds 30
    $file = @((Update-Taches $C $M).Effets)
    if ($Pendant) { $file += @(& $Pendant $M) }
    [void](Get-Vue $M)
  }
}
function Finir($M, $Effet, [string]$Fin) { $t = $Effet.Valeur; $t.Fin = ConvertFrom-Json $Fin; return Complete-Tache $M $t }
function Types($Effets) { return , [object[]]@(@($Effets) | Where-Object { $_ } | ForEach-Object { if ($_.Type -eq 'tache') { 'tache ' + $_.Valeur.Action } else { $_.Type } }) }
$etatJson = ConvertTo-Json (New-EtatFactice) -Depth 12 -Compress
$etatVideJson = ConvertTo-Json (New-EtatFactice @{ installe = $false; versions = $null; disques = $false; pack4k = @{ present = $false; complet = $false; groupes = @() }; videos = @() }) -Depth 12 -Compress
$finOk = '{"type":"fin","ok":true,"resultat":' + $etatJson + '}'
$disquesJson = ConvertTo-Json (New-DisquesFactices 1, 2, 3, 4) -Depth 6 -Compress

Test 'Ligne de commande : espaces, guillemets, barres finales, vide' {
  Egal '-Racine "C:\Mes jeux\l''été" "" "a\"b" "C:\x y\\" C:\sans\' (ConvertTo-LigneCommande '-Racine', "C:\Mes jeux\l'été", '', 'a"b', 'C:\x y\', 'C:\sans\')
  Egal '"a b\\\"c"' (ConvertTo-LigneCommande @('a b\"c'))
}
Test 'Suivi : ligne coupée au milieu d''un accent, ligne illisible, fichier absent' {
  param($d)
  $f = [IO.Path]::Combine($d, 's.jsonl'); Egal 0 (Read-Suivi $f 0).Evenements.Count
  $un = [Text.Encoding]::UTF8.GetBytes("{`"type`":`"info`",`"texte`":`"été`"}`n"); $deux = [Text.Encoding]::UTF8.GetBytes("pas du json`n{`"type`":`"info`",`"texte`":`"é"); $coupe = $deux[0..($deux.Length - 2)]
  [IO.File]::WriteAllBytes($f, [byte[]]($un + $coupe))
  # Tenu ouvert en écriture, comme par la tâche.
  $tenu = New-Object IO.FileStream($f, [IO.FileMode]::Append, [IO.FileAccess]::Write, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
  try {
    $l = Read-Suivi $f 0; Egal 1 $l.Evenements.Count; Egal 'été' $l.Evenements[0].texte
    $reste = [byte[]](@($deux[$deux.Length - 1]) + [Text.Encoding]::UTF8.GetBytes("`"}`n")); $tenu.Write($reste, 0, $reste.Length); $tenu.Flush()
    $l2 = Read-Suivi $f $l.Position; Egal 1 $l2.Evenements.Count; Egal 'é' $l2.Evenements[0].texte
    Egal 0 (Read-Suivi $f $l2.Position).Evenements.Count; Egal $tenu.Length $l2.Position
  } finally { $tenu.Dispose() }
}
Test 'Nombres et durées en français' {
  Egal '0 o' (Format-Octets 0); Egal '17 Go' (Format-Octets 17373067734); Egal '1,1 Go' (Format-Octets 1146026681); Egal '59 Mo' (Format-Octets 58599439); Egal '2 Ko' (Format-Octets 2048)
  Egal '18,8 Mo/s' (Format-Debit 18769510); Egal '0 Ko/s' (Format-Debit -5)
  Egal '' (Format-Duree $null); Egal 'moins d''une minute' (Format-Duree 59); Egal 'environ 1 min' (Format-Duree 60); Egal 'environ 59 min' (Format-Duree 3540); Egal 'environ 1 h 00' (Format-Duree 3541); Egal 'environ 2 h 05' (Format-Duree 7500); Egal 'environ 12 h' (Format-Duree 43200); Egal 'environ 3 jours' (Format-Duree 259200)
  Egal '0 vidéo' (Format-Compte 0 'vidéo' 'vidéos'); Egal '1 vidéo' (Format-Compte 1 'vidéo' 'vidéos'); Egal '2 vidéos' (Format-Compte 2 'vidéo' 'vidéos')
  Egal '1 234 567' (Format-Entier 1234567); Egal '812' (Format-Entier 812)
}
Test 'Typographie et chemins' {
  $n = [string][char]0xA0; $a = [string][char]0x2019
  Egal "Prêt${n}? Il reste 3${n}Go, l${a}été «${n}ici${n}» à 64${n}%" (Format-Typo 'Prêt ? Il reste 3 Go, l''été « ici » à 64 %')
  Egal 'C:\jeux' (Format-Chemin 'C:\jeux')
  $c = Format-Chemin 'C:\Utilisateurs\Exemple\Documents\Sauvegarde de mon vieil ordinateur\Copies de mes disques\Legend of Dragoon' 60
  Vrai ($c.Length -le 60 -and $c.StartsWith('C:\') -and $c.EndsWith('\Legend of Dragoon')) $c
}
Test 'Réglages : un contenu inattendu donne des valeurs sûres' {
  $r = ConvertTo-Reglages (ConvertFrom-Json '{"mode":"autre","effetsHD":"oui","videosHD":false,"pack4k":{"actif":false,"groupes":["boss","cinema","decors"]}}')
  Egal 'hd' $r.mode; Egal $true $r.effetsHD; Egal $false $r.videosHD; Egal $false $r.pack4k.actif; Egal @('decors', 'boss') $r.pack4k.groupes
  Egal 12 (ConvertTo-Reglages $null).pack4k.groupes.Count; Egal $true $r.formesRondes
  Egal $false (ConvertTo-Reglages (ConvertFrom-Json '{"formesRondes":false}')).formesRondes
}
Test 'Réglages : arrondir les autres personnages va avec les modèles HD' {
  $m = New-ModeleFactice 'accueil'; $v = Get-Vue $m; Egal $true $v['ReglageFormes.IsChecked']; Egal $true $v['ReglageFormes.IsEnabled']
  $e = Invoke-Action $m 'reglage:formesRondes'; Egal @('tache regler') (Types $e); Egal $false $e.Valeur.Demande.reglages.formesRondes; Egal $false (Get-Vue $m)['ReglageFormes.IsChecked']
  # Sans les modèles HD, le jeu garde toutes ses formes : la case le montre, et le choix revient avec eux.
  $m = New-ModeleFactice 'accueil'; $m.Reglages.mode = 'origine'; $v = Get-Vue $m; Egal $false $v['ReglageFormes.IsChecked']; Egal $false $v['ReglageFormes.IsEnabled']; Egal $true $m.Reglages.formesRondes
}

Test 'Première installation : pas d''options sans les 4 disques' {
  $m = New-Modele; $e = Add-Tache $m 'etat'
  Egal @() (Types (Finir $m $e "{`"type`":`"fin`",`"ok`":true,`"resultat`":$etatVideJson}")); Egal 'disques' $m.Page
  [void](Invoke-Action $m 'page:accueil'); Egal 'disques' $m.Page
  $e = Invoke-Action $m 'dossier-choisi' "D:\l'été"; Egal @('tache chercher-disques') (Types $e); Egal "D:\l'été" $e.Valeur.Demande.dossier
  Egal @() (Types (Invoke-Action $m 'dossier-choisi' 'D:\autre'))
  $trois = ConvertTo-Json (New-DisquesFactices 1, 2, 4) -Depth 6 -Compress
  [void](Finir $m $e "{`"type`":`"fin`",`"ok`":true,`"resultat`":$trois}")
  $v = Get-Vue $m; Egal @('allume', 'allume', '', 'allume') @(1..4 | ForEach-Object { $v["Disque$_.Tag"] }); Egal $false $v['BoutonVersOptions.IsEnabled']
  [void](Invoke-Action $m 'page:options'); Egal 'disques' $m.Page
  $m.Disques = New-DisquesFactices 4, 3, 2, 1
  Egal @('place') (Types (Invoke-Action $m 'page:options')); Egal 'options' $m.Page
  $e = Invoke-Action $m 'installer'; Egal @('tache installer') (Types $e); Egal 'installation' $m.Page
  Egal @(1..4 | ForEach-Object { "D:\Mes jeux\L'été\Legend of Dragoon (France) (Disc $_).bin" }) $e.Valeur.Demande.disques
  Egal $false $e.Valeur.Demande.pack4k.choisi; Egal $true $e.Valeur.Demande.raccourci
  Egal @() (Types (Invoke-Action $m 'page:options')); Egal 'installation' $m.Page
}
Test 'Options : la place manquante bloque l''installation' {
  $m = New-ModeleFactice 'options' (ConvertFrom-Json $etatVideJson); $m.Disques = New-DisquesFactices 1, 2, 3, 4
  $m.PlaceLibre = [long]10e9; Egal $true (Get-Vue $m)['BoutonInstaller.IsEnabled']
  $m.PlaceLibre = [long]10e9 - 1; $v = Get-Vue $m; Egal $false $v['BoutonInstaller.IsEnabled']; Egal 'Visible' $v['PlaceManque.Visibility']
  $m.PlaceLibre = [long]24e9; [void](Invoke-Action $m 'option:pack4k'); $v = Get-Vue $m; Egal $false $v['BoutonInstaller.IsEnabled']; Vrai ($v['PlaceAlerte.Text'] -like '*Sans les décors 4K*') $v['PlaceAlerte.Text']
}
Test 'Options : la fenêtre demande la même place que l''installation' {
  $rien = @{ present = $false; complet = $false; groupes = @() }
  $m = New-ModeleFactice 'options' (New-EtatFactice @{ installe = $false; disques = $false; place = @{ base = [long]4510000000; pack4k = [long]17e9 }; pack4k = $rien }); $m.Disques = New-DisquesFactices 1, 2, 3, 4
  $texte = { (Get-Vue $m)['PlaceTexte.Text'].Replace([char]0xA0, [char]' ') }
  $m.PlaceLibre = [long]4510000000; Egal $true (Get-Vue $m)['BoutonInstaller.IsEnabled'] 'exactement assez'; Vrai (& $texte).StartsWith('Place nécessaire : 4,6 Go') (& $texte)
  $m.PlaceLibre--; Egal $false (Get-Vue $m)['BoutonInstaller.IsEnabled']
  # Le pack à moitié téléchargé, puis entier.
  $m.Option4K = $true; $m.PlaceLibre = [long]10e9; Egal $false (Get-Vue $m)['BoutonInstaller.IsEnabled']
  $m.Etat.place.pack4k = [long]2e9; Egal $true (Get-Vue $m)['BoutonInstaller.IsEnabled']; $m.Etat.place.pack4k = 0; Egal (Get-PlaceBaseDemandee $m) (Get-PlaceDemandee $m)
  # Deux images dans OneDrive : copiées d'abord, sauf si les disques sont déjà lus.
  $m.Option4K = $false; foreach ($i in 0, 2) { $m.Disques.disques[$i] | Add-Member copie $true; $m.Disques.disques[$i] | Add-Member octets ([long]700e6) }
  Egal ([long]5910000000) (Get-PlaceDemandee $m); $m.Etat.disques = $true; Egal ([long]4510000000) (Get-PlaceDemandee $m)
  # Le noyau ne sait pas : les nombres du README.
  $m.Etat.place = [pscustomobject]@{ base = $null; pack4k = $null }; $m.Option4K = $true; Egal ([long]28e9) (Get-PlaceDemandee $m)
  # De retour après un arrêt, l'état est relu : une partie est déjà en place.
  $m.Etat.disques = $false; $m.Page = 'installation'; $m.ErreurInstallation = @{ Annule = $true; Texte = ''; Aide = '' }; Egal @('place', 'tache etat') (Types (Invoke-Action $m 'page:options')); Egal @('place') (Types (Invoke-Action $m 'page:options'))
}
Test 'Reprise depuis le bandeau : « Changer les choix » marche si elle s''arrête' {
  $m = New-ModeleFactice 'disques' (ConvertFrom-Json $etatVideJson); $m.Reprise = [pscustomobject]@{ disques = @('D:\1.bin', 'D:\2.bin', 'D:\3.bin', 'D:\4.bin'); pack4k = [pscustomobject]@{ choisi = $true } }
  $e = Invoke-Action $m 'reprendre-installation'; Egal @('tache installer') (Types $e); [void](Finir $m $e '{"type":"annule"}')
  [void](Invoke-Action $m 'page:options'); Egal 'options' $m.Page; Egal @('D:\1.bin', 'D:\2.bin', 'D:\3.bin', 'D:\4.bin') (Get-DemandeInstallation $m).disques; Egal $true $m.Option4K
}
Test 'Tâche entière, dans un dossier avec espace, accent et apostrophe' {
  param($d)
  $c = New-RacineEssai $d @{
    installer = "{`"type`":`"etape`",`"id`":`"a`",`"titre`":`"Étape`",`"n`":1,`"sur`":2}`n{`"type`":`"progres`",`"id`":`"a`",`"fait`":5,`"total`":10,`"unite`":`"octets`",`"debit`":1,`"reste`":5}`n{`"attendre`":`"suite`"}`n$finOk"
    'chercher-maj' = '{"type":"fin","ok":true,"resultat":{"composants":[{"id":"java","installee":"1","disponible":"1","etat":"a-jour"}]}}'
  }
  $m = New-ModeleFactice 'options' (ConvertFrom-Json $etatVideJson); $m.Disques = New-DisquesFactices 1, 2, 3, 4; $vu = @{ Pourcent = '' }
  [void](Wait-Taches $c $m (Invoke-Action $m 'installer') { param($m) $p = (Get-Vue $m)['InstallationPourcent.Text']; if ($p) { $vu.Pourcent = $p; [IO.File]::WriteAllText([IO.Path]::Combine($d, 'scenario', 'suite'), '') } })
  Egal 'accueil' $m.Page; Vrai $m.Avis 'message de fin'; Egal ('50' + [char]0xA0 + '%') $vu.Pourcent; Egal 1 @($m.Composants).Count; Egal @('decors', 'arenes', 'monde', 'terrain', 'reperes', 'personnages', 'menus', 'combats', 'sorts', 'boss', 'ecran', 'titre') (Get-TousGroupes)
  $recu = Read-Json ([IO.Path]::Combine($d, 'scenario', 'installer.recu.json')); Egal 4 @($recu.disques).Count; Egal "D:\Mes jeux\L'été\Legend of Dragoon (France) (Disc 1).bin" $recu.disques[0]
  # La recherche discrète a effacé son suivi, l'installation a gardé le sien.
  Egal 0 @(Get-ChildItem -LiteralPath $c.Journaux -Filter '*chercher-maj*').Count; Egal 1 @(Get-ChildItem -LiteralPath $c.Journaux -Filter '*installer.jsonl').Count
}
Test 'Annuler puis reprendre : même demande, page gardée' {
  param($d)
  $c = New-RacineEssai $d @{ installer = "{`"type`":`"etape`",`"id`":`"a`",`"titre`":`"A`",`"n`":1,`"sur`":2}`n{`"pause`":20000}`n$finOk" }
  $m = New-ModeleFactice 'options' (ConvertFrom-Json $etatVideJson); $m.Disques = New-DisquesFactices 1, 2, 3, 4; $m.Option4K = $true
  [void](Wait-Taches $c $m (Invoke-Action $m 'installer') { param($m) $t = Get-Travail $m; if ($t -and $t.Etape -and !$t.Annulation) { Invoke-Action $m 'annuler' } })
  Egal 'installation' $m.Page; Egal $true $m.ErreurInstallation.Annule
  $v = Get-Vue $m; Egal 'Visible' $v['BoutonReprendre.Visibility']; Egal 'Collapsed' $v['InstallationErreur.Visibility']; Egal 'Collapsed' $v['BoutonAnnulerInstallation.Visibility']
  Egal 'Partie 1 sur 2' $v['InstallationCompte.Text'] 'où elle en était'; Egal 'A' $v['InstallationEtape.Text']; Egal 2 @($v['InstallationPas.ItemsSource']).Count
  $avant = $m.DemandeInstallation; $m.Option4K = $false; $e = Invoke-Action $m 'installer'
  Egal @('tache installer') (Types $e); Egal $true $e.Valeur.Demande.pack4k.choisi; Vrai ([object]::ReferenceEquals($avant, $e.Valeur.Demande)) 'même demande'; Egal $null $m.ErreurInstallation
}
Test 'Une tâche tuée devient une erreur expliquée' {
  param($d)
  $c = New-RacineEssai $d @{ verifier = "{`"type`":`"info`",`"texte`":`"a`"}`n{`"brusque`":`"{type`"}" }
  $m = New-ModeleFactice 'outils'; [void](Wait-Taches $c $m (Invoke-Action $m 'verifier'))
  Vrai ($m.Dialogue -and $m.Dialogue.Texte -like '*sans prévenir*') 'dialogue'; Egal 'journal' $m.Dialogue.Boutons[0].Action
}
Test 'Reprise : la fenêtre ne touche pas aux images, une tâche les relit seulement si l''installation est incomplète' {
  param($d)
  $c = New-RacineEssai $d @{ 'chercher-reprise' = '{"type":"fin","ok":true,"resultat":{"ok":true}}' }; New-Dossier $c.Journaux
  $loin = @(1..4 | ForEach-Object { "\\serveur-eteint\jeux\CD$_.bin" }); Write-Json ([IO.Path]::Combine($c.Journaux, 'installer.demande.json')) @{ disques = $loin; pack4k = @{ choisi = $false } }
  # Lue sans regarder si les fichiers existent.
  $vue = Read-Reprise $c; Egal $loin @($vue.disques)
  foreach ($nom in 'Read-Reprise', 'New-Modele', 'Set-Etat', 'Get-Vue') { Vrai ((Get-Command $nom).ScriptBlock.ToString() -notmatch 'IO\.File\]::|IO\.Directory\]::|Test-Path|Get-Item') $nom }
  # Installé : aucune tâche ne les relit.
  $m = New-Modele; $m.DerniereDemande = $vue; Egal @('tache chercher-maj') (Types (Finir $m (Add-Tache $m 'etat') $finOk)); Egal $null $m.Reprise; Egal @() (Types (Finir $m (Add-Relecture $m) $finOk)) 'relecture'
  # Incomplet : une tâche discrète, et le choix d'un dossier reste possible pendant qu'elle attend le réseau.
  $m = New-Modele; $m.DerniereDemande = $vue; $e = Finir $m (Add-Tache $m 'etat') "{`"type`":`"fin`",`"ok`":true,`"resultat`":$etatVideJson}"
  Egal @('tache chercher-reprise') (Types $e); Egal $loin @($e.Valeur.Demande.disques); Egal 'disques' $m.Page; Egal $null (Get-Travail $m)
  $v = Get-Vue $m; Egal 'Collapsed' $v['BandeauReprise.Visibility']; Egal $true $v['BoutonDossier.IsEnabled']; Egal @('tache chercher-disques') (Types (Invoke-Action $m 'dossier-choisi' 'D:\x')); $m.Taches.RemoveAt(1)
  [void](Wait-Taches $c $m $e); Egal 'Visible' (Get-Vue $m)['BandeauReprise.Visibility']; Egal $loin @((Invoke-Action $m 'reprendre-installation').Valeur.Demande.disques)
  # Images absentes ou tâche en panne : rien n'est proposé, rien ne dérange.
  foreach ($fin in '{"type":"fin","ok":true,"resultat":{"ok":false}}', '{"type":"erreur","code":"x","texte":"Panne.","aide":""}') {
    $m = New-Modele; $m.DerniereDemande = $vue; $e = Finir $m (Add-Tache $m 'etat') "{`"type`":`"fin`",`"ok`":true,`"resultat`":$etatVideJson}"
    Egal @() (Types (Finir $m $e $fin)); Egal $null $m.Reprise; Egal $null $m.Dialogue; Egal @() (Types (Finir $m (Add-Relecture $m) "{`"type`":`"fin`",`"ok`":true,`"resultat`":$etatVideJson}")) 'une seule fois'
  }
  # Installé au départ, puis des fichiers disparaissent.
  $m = New-Modele; $m.DerniereDemande = $vue; [void](Finir $m (Add-Tache $m 'etat') $finOk); Egal @('tache chercher-reprise') (Types (Finir $m (Add-Relecture $m) "{`"type`":`"fin`",`"ok`":true,`"resultat`":$etatVideJson}"))
}
Test 'Reprise : les vraies images, relues par le noyau' {
  param($d)
  . ([IO.Path]::Combine($PSScriptRoot, 'Faux.ps1'))
  $c = Get-Chemins "$d/LOD"; $i = @(New-Images "$d/mes disques")
  Egal $true (Test-Reprise $c @{ disques = $i }).ok; [IO.File]::Delete($i[2]); Egal $false (Test-Reprise $c @{ disques = $i }).ok
  Egal $false (Test-Reprise $c @{ disques = @(New-Images "$d/LOD/disques") }).ok 'dans le dossier du jeu'; Egal $false (Test-Reprise $c $null).ok
  $x = Invoke-Tache $d $c.Racine 'chercher-reprise' @{ disques = $i }; Egal 0 $x.code; Egal $false $x.derniere.resultat.ok; Egal $false ([IO.Directory]::Exists($c.Journaux)) 'sans verrou ni écriture'
}
Test 'Reprise proposée seulement si la dernière demande est complète' {
  param($d)
  $c = Get-Chemins $d; New-Dossier $c.Journaux; Egal $null (Read-Reprise $c)
  $f = @(1..4 | ForEach-Object { $x = [IO.Path]::Combine($d, "d$_.bin"); [IO.File]::WriteAllText($x, ''); $x })
  Write-Json ([IO.Path]::Combine($c.Journaux, 'installer.demande.json')) @{ disques = $f; pack4k = @{ choisi = $true; archive = $null; groupes = @('decors') }; raccourci = $false }
  $m = New-ModeleFactice 'disques' (ConvertFrom-Json $etatVideJson); $m.Reprise = Read-Reprise $c
  $e = Invoke-Action $m 'reprendre-installation'; Egal @('tache installer') (Types $e); Egal $f @($e.Valeur.Demande.disques)
  Write-Json ([IO.Path]::Combine($c.Journaux, 'installer.demande.json')) @{ disques = $f[0..2] }; Egal $null (Read-Reprise $c)
}

Test 'Réglages : un seul enregistrement à la fois, Jouer attend le dernier' {
  $m = New-ModeleFactice 'accueil'
  $e = Invoke-Action $m 'reglage:effetsHD'; Egal @('tache regler') (Types $e); Egal $false $e.Valeur.Demande.reglages.effetsHD
  Egal @() (Types (Invoke-Action $m 'reglage:mode')); Egal @() (Types (Invoke-Action $m 'groupe:boss')); Egal @() (Types (Invoke-Action $m 'jouer')); Egal $false (Get-Vue $m)['BoutonJouer.IsEnabled']
  # La première demande n'a pas bougé avec les clics suivants.
  Egal 'hd' $e.Valeur.Demande.reglages.mode; Egal 12 $e.Valeur.Demande.reglages.pack4k.groupes.Count
  $e2 = Finir $m $e ('{"type":"fin","ok":true,"resultat":' + (ConvertTo-Json $e.Valeur.Demande.reglages -Compress -Depth 5) + '}')
  Egal @('tache regler') (Types $e2); Egal 'origine' $e2.Valeur.Demande.reglages.mode; Egal 11 $e2.Valeur.Demande.reglages.pack4k.groupes.Count; Egal 'origine' $m.Reglages.mode
  $e3 = Finir $m $e2 ('{"type":"fin","ok":true,"resultat":{"reglages":' + (ConvertTo-Json $e2.Valeur.Demande.reglages -Compress -Depth 5) + '}}')
  Egal @('tache jouer') (Types $e3); Egal 'origine' $e3.Valeur.Demande.mode
}
Test 'Décors 4K : une partie ajoutée au launcher est proposée à qui a déjà le pack' {
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @('decors'); nouveaux = @('menus', 'combats') } }); $v = Get-Vue $m
  Egal 'De nouveaux décors à ajouter.' $v['Reglage4KTexte.Text']; Egal 'Les ajouter' $v['BoutonGroupes.Content']; Egal 'page:pack4k' $v['BoutonGroupes.Tag']
  Egal 'De nouvelles parties à ajouter' $v['Pack4KEtat.Text']; Egal 'Menus et dialogues, Affichage des combats. Le reste est déjà là et ne sera pas repris.' $v['Pack4KTexte.Text']
  Egal 'Ajouter' $v['Bouton4KInstaller.Content']; Egal @('menus', 'combats') @((Invoke-Action $m 'pack4k-installer').Valeur.Demande.groupes)
  # Des fichiers manquent, ou l'état vient d'un launcher d'avant : le texte habituel.
  $v = Get-Vue (New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @() } })); Egal 'Il manque des fichiers' $v['Pack4KEtat.Text']; Egal 'Compléter' $v['BoutonGroupes.Content']
  $m = New-ModeleFactice 'pack4k' (New-EtatFactice @{ pack4k = @{ present = $true; complet = $false; groupes = @('decors') } }); Egal 12 (Invoke-Action $m 'pack4k-installer').Valeur.Demande.groupes.Count
}
Test 'Décocher le dernier groupe 4K : la liste vide tient de la fenêtre au noyau, et au retour' {
  param($d)
  $c = Get-Chemins $d; $m = New-ModeleFactice 'pack4k'
  foreach ($g in @(Get-TousGroupes | ForEach-Object { $_ })) {
    $e = Invoke-Action $m "groupe:$g"
    # Le même trajet que la vraie tâche : demande en JSON, noyau, suivi en JSON.
    Write-Json "$d/demande.json" $e.Valeur.Demande; $r = Set-Reglages $c (Read-Json "$d/demande.json"); Initialize-Suivi "$d/s.jsonl"; Write-Suivi 'fin' ([ordered]@{ ok = $true; resultat = $r })
    $t = $e.Valeur; $t.Fin = @(Lire-Suivi "$d/s.jsonl")[-1]; Egal @() (Types (Complete-Tache $m $t))
    Vrai (@($m.Reglages.pack4k.groupes) -cnotcontains $g) $g
  }
  Egal @() $m.Reglages.pack4k.groupes; Egal @() (Get-Reglages $c).pack4k.groupes; Egal 0 @((Get-LignesGroupes $m $true) | Where-Object { $_.Coche }).Count; Vrai ([IO.File]::ReadAllText($c.Reglages) -match '"groupes":\s*\[\s*\]') 'un tableau vide sur le disque'
  # Relu à l'ouverture, puis recoché : le premier groupe revient seul.
  Set-Etat $m (ConvertFrom-Json (ConvertTo-Json -Depth 9 -InputObject @{ installe = $true; reglages = (Get-Reglages $c) })); Egal @() $m.Reglages.pack4k.groupes
  Egal @('boss') (Invoke-Action $m 'groupe:boss').Valeur.Demande.reglages.pack4k.groupes
  # Un champ absent donne toujours les douze groupes, sous toutes les formes.
  foreach ($x in @{}, @{ pack4k = @{ actif = $true } }, (ConvertFrom-Json '{"pack4k":{"actif":true}}')) { Egal 12 @((ConvertTo-Reglages $x).pack4k.groupes).Count }
  foreach ($x in @{ pack4k = @{ groupes = @() } }, (ConvertFrom-Json '{"pack4k":{"groupes":[]}}')) { Egal @() (ConvertTo-Reglages $x).pack4k.groupes }
}
Test 'Réglage refusé : l''ancien revient et le jeu ne part pas' {
  $m = New-ModeleFactice 'accueil'; $e = Invoke-Action $m 'reglage:effetsHD'; [void](Invoke-Action $m 'jouer')
  Egal @() (Types (Finir $m $e '{"type":"erreur","code":"occupe","texte":"Occupé.","aide":""}')); Egal $true $m.Reglages.effetsHD; Vrai $m.Dialogue 'dialogue'; Egal $true (Get-Vue $m)['BoutonJouer.IsEnabled']
}
Test 'Une relecture de l''installation n''écrase pas un réglage en cours' {
  $m = New-ModeleFactice 'accueil'; $lecture = Add-Relecture $m; [void](Invoke-Action $m 'reglage:effetsHD')
  [void](Finir $m $lecture $finOk); Egal $false $m.Reglages.effetsHD
}
Test 'Jouer : la fenêtre attend celle du jeu avant de se réduire' {
  param($d)
  $c = Get-Chemins $d; $m = New-ModeleFactice 'accueil'; $e = Invoke-Action $m 'jouer'; Egal @('tache jouer') (Types $e); Egal @() (Types (Invoke-Action $m 'jouer')); $t = $e.Valeur
  $moi = [Diagnostics.Process]::GetCurrentProcess(); $t.Processus = $moi; $t.Suivi = [IO.Path]::Combine($d, 's.jsonl')
  [IO.File]::WriteAllText($t.Suivi, "{`"type`":`"jeu`",`"pid`":$($moi.Id)}`n"); $u = Update-Taches $c $m
  if ($moi.MainWindowHandle -eq [IntPtr]::Zero) { Egal @() (Types $u.Effets); Egal $false $t.Reduit; Vrai ((Get-Vue $m)['EtatTexte.Text'] -like '*quelques secondes*') 'attente dite' }
  $t.Reduit = $false; $t.JeuDepuis = [DateTime]::UtcNow.AddSeconds(-46); Egal @('reduire') (Types (Update-Taches $c $m).Effets); Egal @() (Types (Update-Taches $c $m).Effets)
  Egal @() (Types (Invoke-Action $m 'annuler'))
}
Test 'Fin du jeu : retour simple, arrêt anormal, refus de démarrer' {
  $m = New-ModeleFactice 'accueil'; Egal @('restaurer', 'tache etat') (Types (Finir $m (Invoke-Action $m 'jouer') '{"type":"fin","ok":true,"resultat":{"code":0}}')); Egal $null $m.Dialogue
  $m = New-ModeleFactice 'accueil'; Egal @('restaurer', 'tache etat') (Types (Finir $m (Invoke-Action $m 'jouer') '{"type":"erreur","code":"jeu","texte":"Arrêt.","aide":"Journal : C:\\x\\jeu.log"}'))
  Vrai ($m.Dialogue.Titre -like '*tout seul') 'titre'; Egal 'C:\x\jeu.log' (Invoke-Action $m $m.Dialogue.Boutons[0].Action).Valeur
  $m = New-ModeleFactice 'accueil'; [void](Finir $m (Invoke-Action $m 'jouer') '{"type":"fin","ok":true,"resultat":{"code":-1073741819}}'); Vrai ($m.Dialogue.Titre -like '*tout seul') 'code négatif'
  $m = New-ModeleFactice 'accueil'; [void](Finir $m (Invoke-Action $m 'jouer') '{"type":"erreur","code":"jeu-refuse","texte":"Refus.","aide":"Détail : x\nJournal : C:\\x\\j.log"}'); $m.Taches.Clear()
  Egal 'Refus.' $m.Dialogue.Texte; Egal 'Détail : x' $m.Dialogue.Aide; Egal @('tache verifier') (Types (Invoke-Action $m $m.Dialogue.Boutons[2].Action)); Egal $null $m.Dialogue
}
Test 'Des fichiers manquent : retour à l''installation, qui repart d''un clic' {
  $m = New-ModeleFactice 'options' (ConvertFrom-Json $etatVideJson); $m.Disques = New-DisquesFactices 1, 2, 3, 4
  [void](Finir $m (Invoke-Action $m 'installer') $finOk); Egal 'accueil' $m.Page
  [void](Finir $m (Add-Relecture $m) "{`"type`":`"fin`",`"ok`":true,`"resultat`":$etatVideJson}"); Egal 'disques' $m.Page; $m.Taches.Clear()
  Egal 'Visible' (Get-Vue $m)['BandeauReprise.Visibility']; Egal @('tache installer') (Types (Invoke-Action $m 'reprendre-installation'))
}
Test 'Disques refusés et disques manquants ne se disent pas pareil' {
  $m = New-ModeleFactice 'disques' (ConvertFrom-Json $etatVideJson); $m.Disques = New-DisquesFactices @(1) @(@{ chemin = 'D:\x.bin'; texte = 'x.bin est bien le disque 3, mais le fichier est incomplet.' })
  $v = Get-Vue $m; Egal @('Reconnu', 'Manquant', 'Refusé', 'Manquant') @(1..4 | ForEach-Object { $v["DisqueTexte$_.Text"] })
}
Test 'Disques dans OneDrive : dits, sans bloquer' {
  $m = New-ModeleFactice 'disques' (ConvertFrom-Json $etatVideJson); $m.Disques = New-DisquesFactices 1, 2, 3, 4; $m.Disques.disques[1] | Add-Member -NotePropertyName copie -NotePropertyValue $true
  $v = Get-Vue $m; Egal 'Reconnu' $v['DisqueTexte1.Text']; Egal 'Reconnu, sera copié' $v['DisqueTexte2.Text']; Egal 'allume' $v['Disque2.Tag']; Egal 'Visible' $v['DisquesCopie.Visibility']; Egal $true $v['BoutonVersOptions.IsEnabled']; Egal 'Collapsed' $v['CarteProblemes.Visibility']
  $m.Disques = New-DisquesFactices 1, 2, 3, 4; Egal 'Collapsed' (Get-Vue $m)['DisquesCopie.Visibility']
}
Test 'Lecture des disques : la ligne info est en vue, la barre vit à zéro' {
  $m = New-ModeleFactice 'installation' (ConvertFrom-Json $etatVideJson); $t = Add-TacheFactice $m 'installer' '{"type":"etape","id":"disques","titre":"Lecture","n":4,"sur":6}
{"type":"info","texte":"La barre ne bougera que plus tard."}
{"type":"progres","id":"disques","fait":0,"total":111000,"unite":"elements","debit":0,"reste":null}'
  $v = Get-Vue $m; Egal 'Visible' $v['InstallationInfo.Visibility']; Egal 'La barre ne bougera que plus tard.' $v['InstallationInfo.Text']; Egal 'inconnu' $v['InstallationBarre.Tag']; Egal '' $v['InstallationPourcent.Text']
  [void](Receive-Evenement $m $t (ConvertFrom-Json '{"type":"etape","id":"etat","titre":"Suite","n":5,"sur":6}')); Egal 'Collapsed' (Get-Vue $m)['InstallationInfo.Visibility']
}
Test 'Fermer : question pendant une tâche, jamais pendant le jeu' {
  $m = New-ModeleFactice 'accueil'; Egal @('fermer') (Types (Invoke-Action $m 'fermer'))
  [void](Invoke-Action $m 'jouer'); Egal @('fermer') (Types (Invoke-Action $m 'fermer'))
  $m = New-ModeleFactice 'pack4k'; $e = Invoke-Action $m 'verifier'; Egal @() (Types (Invoke-Action $m 'fermer')); Vrai $m.Dialogue 'question'
  [void](Invoke-Action $m 'echap'); Egal $null $m.Dialogue; Egal $false $m.FermerApres
  [void](Invoke-Action $m 'fermer'); Egal @('annuler') (Types (Invoke-Action $m 'fermer-annuler')); Egal @() (Types (Invoke-Action $m 'fermer'))
  Egal 'annuler' (Get-Vue $m)['BoutonAnnuler.Tag']; $e.Valeur.AnnulationDepuis = [DateTime]::UtcNow.AddSeconds(-21); Egal 'fermer-sans-attendre' (Get-Vue $m)['BoutonAnnuler.Tag']
  Egal @('fermer') (Types (Finir $m $e '{"type":"annule"}'))
}

Test 'Mises à jour : le moteur et les modèles sur une ligne, pas de bouton pour une version non testée' {
  $m = New-ModeleFactice 'maj'; $m.Composants = New-ComposantsFactices @{ moteur = 'disponible'; hd = 'disponible'; severed = 'non-testee' }
  $l = Get-LignesMaj $m; Egal 4 $l.Count; Egal 'maj:moteur,hd' $l[0].Action; Egal 'Visible' $l[0].VoirBouton
  $s = $l[3]; Egal 'non-testee' $s.Etat; Egal 'Collapsed' $s.VoirBouton; Egal 'Visible' $s.VoirNonTestee; Egal 'maj:' $s.Action
  Egal @() (Types (Invoke-Action $m $s.Action))
  $v = Get-Vue $m; Egal 'Visible' $v['PastilleMaj.Visibility']; Egal '1 mise à jour disponible.' $v['MajResume.Text']
  Egal @('ouvrir-adresse') (Types (Invoke-Action $m $s.ActionPage))
  $e = Invoke-Action $m $l[0].Action; Egal @('moteur', 'hd') $e.Valeur.Demande.composants; Egal $false (Get-LignesMaj $m)[0].Actif
  Egal @('relancer') (Types (Finir $m $e ($finOk.Replace('"installe":true', '"installe":true,"relancer":true'))))
  $m.Composants = New-ComposantsFactices @{ severed = 'non-testee' }; Egal 'Collapsed' (Get-Vue $m)['PastilleMaj.Visibility']
  Egal 3 (Get-LignesMaj (& { $x = New-ModeleFactice 'maj' (New-EtatFactice @{ pack4k = @{ present = $false; complet = $false } }); $x.Composants = $m.Composants; $x })).Count
}
Test 'Revenir : seulement s''il y a une version d''avant, après confirmation' {
  $m = New-ModeleFactice 'maj'; [void](Invoke-Action $m 'revenir'); Egal $null $m.Dialogue; Egal 'Collapsed' (Get-Vue $m)['CartePrecedent.Visibility']
  $m = New-ModeleFactice 'maj' (New-EtatFactice @{ precedent = @{ moteur = '0.0.9' } }); Egal @() (Types (Invoke-Action $m 'revenir')); Vrai $m.Dialogue 'question'
  Egal @('tache revenir') (Types (Invoke-Action $m 'revenir-oui'))
}
Test 'Recherche de mises à jour : au démarrage si voulu, une panne ne dérange pas' {
  $m = New-Modele; $e = Finir $m (Add-Tache $m 'etat') $finOk; Egal 'accueil' $m.Page; Egal @('tache chercher-maj') (Types $e)
  [void](Finir $m $e '{"type":"erreur","code":"reseau","texte":"Pas de connexion.","aide":""}'); Egal $null $m.Dialogue; Vrai ((Get-Vue $m)['MajResume.Text'] -like '*Pas de connexion*') 'texte'
  $m = New-Modele; Egal @() (Types (Finir $m (Add-Tache $m 'etat') $finOk.Replace('"chercherMaj":true', '"chercherMaj":false')))
}

$requis = '{"type":"fichier-requis","id":"pack4k","texte":"Refusé.","url":"https://drive.google.com/x","nom":"pack.zip","octets":100}'
Test 'Fichier à la main : ouvrir, choisir, reprendre' {
  param($d)
  $c = New-RacineEssai $d @{ pack4k = "$requis`n{`"type`":`"erreur`",`"code`":`"fichier-requis`",`"texte`":`"Refusé.`",`"aide`":`"`"}" }
  $m = New-ModeleFactice 'pack4k'; [void](Wait-Taches $c $m (Invoke-Action $m 'pack4k-installer'))
  Egal 'fichier-ouvrir-page' @($m.Dialogue.Boutons | Where-Object { $_.Genre -eq 'principal' })[0].Action
  $e = Invoke-Action $m 'fichier-ouvrir-page'; Egal 'https://drive.google.com/x' $e.Valeur; Egal 'fichier-choisir' @($m.Dialogue.Boutons | Where-Object { $_.Genre -eq 'principal' })[0].Action
  Egal @() (Types (Invoke-Action $m 'fichier-choisi' @{ Chemin = 'C:\x.zip'; Octets = 99 })); Vrai ($m.Dialogue.Titre -like '*pas le bon*') 'taille refusée'
  $e = Invoke-Action $m 'fichier-choisi' @{ Chemin = 'C:\x.zip'; Octets = 100 }; Egal @('tache pack4k') (Types $e); Egal 'C:\x.zip' $e.Valeur.Demande.archive; Egal $null $m.Dialogue
}
Test 'Fichier à la main pendant l''installation : elle reprend avec son chemin' {
  $m = New-ModeleFactice 'options' (ConvertFrom-Json $etatVideJson); $m.Disques = New-DisquesFactices 1, 2, 3, 4; $m.Option4K = $true
  $e = Invoke-Action $m 'installer'; [void](Receive-Evenement $m $e.Valeur (ConvertFrom-Json $requis))
  Egal @() (Types (Finir $m $e '{"type":"erreur","code":"fichier-requis","texte":"Refusé.","aide":""}')); Vrai $m.Dialogue 'dialogue'
  $e = Invoke-Action $m 'fichier-choisi' @{ Chemin = 'C:\x.zip'; Octets = 100 }; Egal @('tache installer') (Types $e); Egal 'C:\x.zip' $e.Valeur.Demande.pack4k.archive; Egal 4 $e.Valeur.Demande.disques.Count; Egal $true $e.Valeur.Demande.pack4k.choisi
}
Test 'Retirer le pack demande confirmation' {
  $m = New-ModeleFactice 'pack4k'; Egal @() (Types (Invoke-Action $m 'pack4k-retirer')); Egal @('tache pack4k-retirer') (Types (Invoke-Action $m 'pack4k-retirer-oui'))
}
Test 'Cinématiques : préparer, améliorer ce qui est coché, mettre en pause' {
  $m = New-ModeleFactice 'cine'; Egal 15 (Get-VideosChoisies $m).Count
  [void](Invoke-Action $m 'cine-tout'); Egal 0 (Get-VideosChoisies $m).Count; Egal @() (Types (Invoke-Action $m 'cine-demarrer'))
  [void](Invoke-Action $m 'video:ROZEH'); [void](Invoke-Action $m 'video:TVRH'); [void](Invoke-Action $m 'video:DEMOH'); Egal @('TVRH', 'ROZEH') (Get-VideosChoisies $m)
  $e = Invoke-Action $m 'cine-demarrer'; Egal @('tache cinematiques-preparer') (Types $e)
  $e = Finir $m $e '{"type":"fin","ok":true,"resultat":{"ok":true}}'; Egal @('tache cinematiques') (Types $e); Egal @('TVRH', 'ROZEH') $e.Valeur.Demande.videos
  Egal ('Mettre en pause') (Get-Vue $m)['BoutonAnnuler.Content']; Egal @('annuler') (Types (Invoke-Action $m 'annuler'))
  Egal @('tache etat') (Types (Finir $m $e '{"type":"annule"}')); Egal $null $m.Dialogue; Egal @('TVRH', 'ROZEH') (Get-VideosChoisies $m)
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPossibles = @{ ok = $false; raison = 'Pas de carte.' } }); Egal @() (Types (Invoke-Action $m 'cine-demarrer')); Egal 'Pas de carte.' (Get-Vue $m)['CineCondition.Text']
}
Test 'Cinématiques prêtes : pas publiées, la page ne change pas' {
  foreach ($e in (New-EtatFactice), (& { $x = New-EtatFactice; $x.PSObject.Properties.Remove('videosPretes'); $x })) {
    $m = New-ModeleFactice 'cine' $e; $v = Get-Vue $m
    Egal 'Collapsed' $v['CartePretes.Visibility']; Egal 'Visible' $v['CarteCine.Visibility']; Egal 'Visible' $v['BoutonCine.Visibility']; Egal 'Collapsed' $v['BoutonCineSecond.Visibility']; Egal 'Visible' $v['CineEssai.Visibility']
    Vrai $v['CineIntro.Text'].StartsWith('Ta carte graphique redessine les vidéos du jeu') $v['CineIntro.Text']; Egal 'Voir les vidéos' $v['BoutonVoirVideos.Content']; Egal @() (Types (Invoke-Action $m 'cine-telecharger'))
  }
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPossibles = @{ ok = $false; raison = 'Pas de carte.' }; videos = @() }); $v = Get-Vue $m
  Egal 'Pas de carte.' $v['CineCondition.Text']; Egal 'Visible' $v['CineNon.Visibility']; Egal 'Collapsed' $v['BoutonCineTout.Visibility']; Egal (Format-Typo 'Aucune vidéo prête pour l''instant.') $v['ReglageVideosTexte.Text']
}
Test 'Cinématiques prêtes : sans publication ou sans rien d''utile à prendre, rien n''est promis' {
  # Pas publié, toutes déjà faites : la page d'avant. Puis un pack qui n'a pas ce qui manque : seule la carte graphique peut le faire.
  foreach ($x in @{ videos = @(Get-NomsVideos); videosPretes = @{ disponible = $false; octets = 0; videos = @() } }, @{ videos = @('DEMOH'); videosPretes = @{ disponible = $true; octets = 0; videos = @() } }) {
    $v = Get-Vue (New-ModeleFactice 'cine' (New-EtatFactice $x)); Egal 'Collapsed' $v['CartePretes.Visibility']; Egal 'Visible' $v['CarteCine.Visibility']; Egal 'Visible' $v['BoutonCine.Visibility']; Egal 'Voir les vidéos' $v['BoutonVoirVideos.Content']
  }
}
Test 'Cinématiques prêtes : sans carte graphique, le téléchargement à la place du refus' {
  $sans = @{ videosPossibles = @{ ok = $false; raison = 'Il faut une carte graphique NVIDIA.' }; videos = @(); videosPretes = (New-PretesFactices) }
  $m = New-ModeleFactice 'cine' (New-EtatFactice $sans); $v = Get-Vue $m; $n = [string][char]0xA0
  Egal 'Visible' $v['CartePretes.Visibility']; Egal 'Collapsed' $v['CarteCine.Visibility'] 'aucun refus'; Egal 'Collapsed' $v['CineEssai.Visibility']; Egal 'Visible' $v['BoutonPretes.Visibility']; Egal $true $v['BoutonPretes.IsEnabled']
  Egal "Télécharger les cinématiques HD (2,7${n}Go)" $v['BoutonPretes.Content']; Vrai $v['PretesTexte.Text'].StartsWith("2,7${n}Go") $v['PretesTexte.Text']
  Egal 'Pas encore téléchargées.' $v['ReglageVideosTexte.Text']; Egal 'Les télécharger' $v['BoutonVoirVideos.Content']; Egal $false $v['ReglageVideos.IsEnabled']; Egal 'Visible' $v['BoutonCineTout.Visibility']
  # Les cases disent quoi prendre.
  [void](Invoke-Action $m 'cine-tout'); $v = Get-Vue $m; Egal 'Coche au moins une vidéo' $v['BoutonPretes.Content']; Egal $false $v['BoutonPretes.IsEnabled']; Egal @() (Types (Invoke-Action $m 'cine-telecharger'))
  [void](Invoke-Action $m 'video:DRAGON2'); [void](Invoke-Action $m 'video:DEMO2'); Egal "Télécharger 2${n}vidéos (300${n}Mo)" (Get-Vue $m)['BoutonPretes.Content']
  Egal 'Choisir la cinématique 4 du CD 1' (Get-LignesVideos $m $null)[3].NomComplet
  $e = Invoke-Action $m 'cine-telecharger'; Egal @('tache cinematiques-telecharger') (Types $e); Egal @('DEMO2', 'DRAGON2') $e.Valeur.Demande.videos
  Egal @() (Types (Invoke-Action $m 'cine-telecharger')) 'une seule à la fois'
}
Test 'Cinématiques prêtes : la carte graphique reste un second choix, seulement si elle convient' {
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPretes = (New-PretesFactices 'DEMOH', 'OPENH', 'WAR1H') }); $v = Get-Vue $m
  Egal 'Visible' $v['CartePretes.Visibility']; Egal 'Visible' $v['CarteCine.Visibility']; Egal 'Collapsed' $v['BoutonCine.Visibility']; Egal 'Visible' $v['BoutonCineSecond.Visibility']; Egal 'Les faire avec ma carte graphique' $v['BoutonCineSecond.Content']; Egal $true $v['BoutonCineSecond.IsEnabled']; Egal 'Compléter' $v['BoutonVoirVideos.Content']
  Egal @('tache cinematiques-preparer') (Types (Invoke-Action $m 'cine-demarrer')); $v = Get-Vue $m; foreach ($b in 'BoutonPretes', 'BoutonCine', 'BoutonCineSecond') { Egal 'Collapsed' $v["$b.Visibility"] $b }
}
Test 'Cinématiques prêtes : en cours, en pause, puis fini' {
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPossibles = @{ ok = $false; raison = 'x' }; videos = @(); videosPretes = (New-PretesFactices) }); $e = Invoke-Action $m 'cine-telecharger'; Egal 18 $e.Valeur.Demande.videos.Count
  foreach ($l in '{"type":"etape","id":"cinematiques-telecharger","titre":"Cinématique 2, CD 1","n":2,"sur":18}', '{"type":"progres","id":"cinematiques-telecharger","fait":60000000,"total":150000000,"unite":"octets","debit":10000000,"reste":9}') { [void](Receive-Evenement $m $e.Valeur (ConvertFrom-Json $l)) }
  $v = Get-Vue $m; $t = { param($cle) $v[$cle].Replace([char]0xA0, [char]' ') }
  Egal 'Cinématiques HD · Cinématique 2, CD 1' (& $t 'TacheTitre.Text'); Egal (Format-Typo 'vidéo 2 sur 18 · 60 Mo sur 150 Mo · 10,0 Mo/s · encore moins d''une minute pour cette vidéo') $v['TacheDetail.Text']; Egal 'Mettre en pause' $v['BoutonAnnuler.Content']; Egal 'Mets les vidéos en pause pour jouer.' $v['EtatTexte.Text']
  $lignes = Get-LignesVideos $m $e.Valeur; Egal @('En attente · DEMOH', 'En cours · OPENH') @($lignes[0..1] | ForEach-Object { $_.Texte }); Egal 'Visible' $lignes[1].VoirEnCours
  # Une vidéo finie se voit tout de suite, sans attendre la fin de la tâche.
  [void](Receive-Evenement $m $e.Valeur (ConvertFrom-Json '{"type":"video","nom":"DEMOH"}')); $w = Get-Vue $m; $lignes = Get-LignesVideos $m $e.Valeur
  Egal @('Améliorée · DEMOH', 'En cours · OPENH', 'En attente · WAR1H') @($lignes[0..2] | ForEach-Object { $_.Texte }); Egal '1 vidéo améliorée sur 18' $w['CineCompte.Text'].Replace([char]0xA0, [char]' '); Egal 17 (Get-Pretes $m).Restantes; Egal ([double]17 * 150e6) (Get-Pretes $m).Total
  Egal @('annuler') (Types (Invoke-Action $m 'annuler')); Egal @('tache etat') (Types (Finir $m $e '{"type":"annule"}')); Vrai ($m.Avis -like 'En pause*') $m.Avis; $m.Taches.Clear()
  $e = Invoke-Action $m 'cine-telecharger'; Egal @('tache etat') (Types (Finir $m $e '{"type":"fin","ok":true,"resultat":{"faites":["DEMOH","OPENH"],"echecs":[]}}')); Egal '2 cinématiques HD prêtes. À voir dans le jeu.' $m.Avis; Egal $null $m.Dialogue; $m.Taches.Clear()
  # Toutes là : plus de bouton, et toujours aucun refus.
  Set-Etat $m (New-EtatFactice @{ videosPossibles = @{ ok = $false; raison = 'x' }; videos = @(Get-NomsVideos); videosPretes = (New-PretesFactices (Get-NomsVideos)) }); $v = Get-Vue $m
  Egal 'Tes cinématiques HD sont prêtes' $v['PretesTitre.Text']; Egal 'Visible' $v['PretesOui.Visibility']; Egal 'Collapsed' $v['BoutonPretes.Visibility']; Egal 'Collapsed' $v['CarteCine.Visibility']; Egal 'Voir les vidéos' $v['BoutonVoirVideos.Content']; Vrai ($v['PretesTexte.Text'] -like 'Le jeu les montre*') $v['PretesTexte.Text']
  $m.Reglages.videosHD = $false; Vrai ((Get-Vue $m)['PretesTexte.Text'] -like (Format-Typo '*coupées sur l''accueil*')) 'réglage coupé'
}
Test 'Cinématiques prêtes : ce qui manque est dit une fois, avec les vidéos concernées' {
  $m = New-ModeleFactice 'cine' (New-EtatFactice @{ videosPretes = (New-PretesFactices) }); $e = Invoke-Action $m 'cine-telecharger'
  [void](Finir $m $e '{"type":"fin","ok":true,"resultat":{"faites":["DEMOH"],"echecs":[{"nom":"TVRH","texte":"Pas le bon disque."},{"nom":"GOAST","texte":"Pas le bon disque."},{"nom":"TREEH","texte":"Pas de place."}]}}')
  Egal '3 vidéos n''ont pas pu être ajoutées' $m.Dialogue.Titre; Egal (@('Cinématiques 5 et 6 : Pas le bon disque.', 'Cinématique 8 : Pas de place.') | ForEach-Object { Format-Typo $_ }) (@($m.Dialogue.Liste) | ForEach-Object { Format-Typo $_ }); Egal @('dialogue-fermer') @($m.Dialogue.Boutons | ForEach-Object { $_.Action }); $m.Taches.Clear(); $m.Dialogue = $null
  $e = Invoke-Action $m 'cine-telecharger'; Egal @('tache etat') (Types (Finir $m $e '{"type":"erreur","code":"cinematiques-absentes","texte":"Les cinématiques prêtes ne sont pas encore disponibles.","aide":"Réessaie plus tard."}')); Egal 'Les cinématiques prêtes ne sont pas encore disponibles.' $m.Dialogue.Texte
}
Test 'Contrôle : rien à dire, ou la liste de ce qui a été réparé' {
  $m = New-ModeleFactice 'outils'; [void](Finir $m (Invoke-Action $m 'verifier') '{"type":"fin","ok":true,"resultat":{"problemes":[],"repares":[]}}'); Egal $null $m.Dialogue; Vrai $m.Avis 'avis'
  $m = New-ModeleFactice 'outils'; [void](Finir $m (Invoke-Action $m 'verifier') '{"type":"fin","ok":true,"resultat":{"problemes":["a"],"repares":["b"]}}'); Egal '1 réparation faite' $m.Dialogue.Titre
  Egal @('a', 'b') @((Get-Vue $m)['DialogueListe.ItemsSource'] | ForEach-Object { $_.Texte }); Egal ([string][char]0x2713) (Get-Vue $m)['DialogueListe.ItemsSource'][1].Puce
  $m = New-ModeleFactice 'outils'; [void](Finir $m (Invoke-Action $m 'verifier') '{"type":"fin","ok":true,"resultat":{"problemes":["a"],"repares":[]}}'); Egal '1 problème trouvé' $m.Dialogue.Titre
}
Test 'Pack refusé par Drive mais le reste réussi : réussite, puis page Décors 4K' {
  foreach ($action in 'maj:pack4k', 'verifier') {
    $m = New-ModeleFactice 'maj'; $e = Invoke-Action $m $action; [void](Receive-Evenement $m $e.Valeur (ConvertFrom-Json $requis))
    $fin = if ($action -eq 'verifier') { '{"type":"fin","ok":true,"resultat":{"problemes":[],"repares":[]}}' } else { $finOk }
    [void](Finir $m $e $fin); Vrai ($m.Dialogue.Texte -like '*le reste a réussi*') "$action : réussite"; Egal $null $m.Requis
    [void](Invoke-Action $m $m.Dialogue.Boutons[1].Action); Egal 'pack4k' $m.Page; Egal $null $m.Dialogue
  }
}
Test 'Se rouvrir : tout de suite, ou après avoir lu ce qui compte' {
  $relance = $finOk.Replace('"installe":true', '"installe":true,"relancer":true')
  $m = New-ModeleFactice 'maj'; $e = Invoke-Action $m 'maj:moteur'; [void](Receive-Evenement $m $e.Valeur (ConvertFrom-Json $requis)); Egal @() (Types (Finir $m $e $relance)); Egal @('relancer') (Types (Invoke-Action $m 'echap'))
  $m = New-ModeleFactice 'maj' (New-EtatFactice @{ precedent = @{ moteur = '0.0.9' } }); $e = Invoke-Action $m 'revenir-oui'; [void](Receive-Evenement $m $e.Valeur (ConvertFrom-Json '{"type":"info","texte":"Tes parties sont inchangées."}'))
  Egal @() (Types (Finir $m $e $relance)); Egal 'Tes parties sont inchangées.' (Get-Vue $m)['DialogueListe.ItemsSource'][0].Texte; Egal @('relancer') (Types (Invoke-Action $m $m.Dialogue.Boutons[0].Action))
}
Test 'Mises à jour hors ligne : jamais « tout est à jour »' {
  $m = New-ModeleFactice 'maj'; $e = Invoke-Action $m 'chercher-maj'; [void](Receive-Evenement $m $e.Valeur (ConvertFrom-Json '{"type":"attention","texte":"Vérifie ta connexion."}'))
  [void](Finir $m $e '{"type":"fin","ok":true,"resultat":{"composants":[]}}'); Egal 'Vérifie ta connexion.' (Get-Vue $m)['MajResume.Text']; Egal $null $m.Dialogue
}

Test 'Rapport : ni nom, ni PC, ni chemin' {
  param($d)
  $c = Get-Chemins $d; New-Dossier $c.Journaux
  $prive = @('Ouvre C:\Users\Jean Dupont\Jeux\LOD été\etat\saves\a.dat : refusé', 'json "D:\\Mes disques\\Jean\\LOD1.bin"', 'java file:/C:/Users/JEANDU~1/AppData/x.jar!/y', 'réseau \\SERVEUR\partage\x', 'PC-DE-JEAN dit bonjour à jean dupont', '/home/jean/x', 'https://github.com/Nicleox/x reste', 'erreur 12:30:45 INFO reste')
  [IO.File]::WriteAllText([IO.Path]::Combine($c.Journaux, 'jeu.log'), ($prive -join "`r`n") + "`r`n" + [IO.Path]::Combine($c.Racine, 'moteur') + "`r`n" + ('```'))
  $m = New-ModeleFactice 'outils'; $r = New-RapportTicket $c $m '10.0.26100.0' @('Jean Dupont', 'PC-DE-JEAN', 'Jean')
  foreach ($mot in 'Jean', 'Dupont', 'JEANDU', 'SERVEUR', 'Mes disques', 'Users', $c.Racine) { Vrai ($r.IndexOf($mot, [StringComparison]::OrdinalIgnoreCase) -lt 0) "$mot dans : $r" }
  foreach ($mot in '0.1.0-beta', '1816', '10.0.26100.0', 'https://github.com/Nicleox/x reste', '12:30:45 INFO reste', '<jeu>', 'refusé') { Vrai $r.Contains($mot) "$mot absent de : $r" }
  Egal 2 ([regex]::Matches($r, '```').Count)
}
Test 'Racine Windows cachée sous toutes ses formes' {
  $t = 'a C:\Jeux\LOD FR\x b C:\\Jeux\\LOD FR\\x c file:/C:/Jeux/LOD%20FR/x d c:/jeux/lod fr/x'
  $r = Hide-Prive $t 'C:\Jeux\LOD FR' @(); Vrai ($r -notmatch '(?i)jeux|lod') $r; Egal 4 ([regex]::Matches($r, '<jeu>').Count)
}
Test 'Ménage : les suivis anciens partent, les journaux restent' {
  param($d)
  $c = Get-Chemins $d; New-Dossier $c.Journaux
  foreach ($i in 10..99) { [IO.File]::WriteAllText([IO.Path]::Combine($c.Journaux, "202601$('{0:00}' -f ($i % 28 + 1))-1200$i-000-pack4k.jsonl"), '') }
  foreach ($n in 'jeu.log', 'installer.demande.json', 'tache.verrou') { [IO.File]::WriteAllText([IO.Path]::Combine($c.Journaux, $n), '') }
  Clear-Suivi $c; Egal 60 @(Get-ChildItem -LiteralPath $c.Journaux -Filter '*.jsonl').Count; Egal 3 @(Get-ChildItem -LiteralPath $c.Journaux | Where-Object { $_.Name -notlike '*.jsonl' }).Count
}

Test 'Lecteur d''écran : un onglet ou une case changé sans clic compte comme un clic, pas un affichage' {
  $m = @{ Page = 'accueil' }; $vus = @{ 'ReglageEffets.IsChecked' = $true }
  Egal $true (Test-Bascule $m $vus 'RadioButton' 'OngletMaj' 'page:maj' $true $null) 'onglet choisi'
  Egal $false (Test-Bascule $m $vus 'RadioButton' 'OngletAccueil' 'page:accueil' $true $null) 'onglet de la page affichée'
  Egal $false (Test-Bascule $m $vus 'RadioButton' 'OngletAccueil' 'page:accueil' $false $null) 'onglet quitté'
  Egal $true (Test-Bascule $m $vus 'CheckBox' 'ReglageEffets' 'reglage:effetsHD' $false $null) 'case décochée'
  Egal $false (Test-Bascule $m $vus 'CheckBox' 'ReglageEffets' 'reglage:effetsHD' $true $null) 'case comme à l''écran'
  $ligne = New-Element ([ordered]@{ Nom = 'Menus'; Coche = $true; Action = 'groupe:menus' })
  Egal $true (Test-Bascule $m $vus 'CheckBox' '' 'groupe:menus' $false $ligne) 'ligne d''une liste décochée'
  Egal $false (Test-Bascule $m $vus 'CheckBox' '' 'groupe:menus' $true $ligne) 'ligne qui vient d''apparaître'
  Egal $false (Test-Bascule $m $vus 'CheckBox' '' '' $true $ligne) 'sans action'
}

# ---- L'écran et le code se correspondent ----
$texteFenetre = [IO.File]::ReadAllText([IO.Path]::Combine($dossierLauncher, 'Fenetre.xaml')); $texteStyle = [IO.File]::ReadAllText([IO.Path]::Combine($dossierLauncher, 'Style.xaml'))
$xaml = [xml]$texteFenetre; $style = [xml]$texteStyle
$tousXaml = @($xaml.SelectNodes('//*')); $tousStyle = @($style.SelectNodes('//*'))
$nommes = @{}; foreach ($n in $tousXaml) { $x = $n.GetAttribute('Name', 'http://schemas.microsoft.com/winfx/2006/xaml'); if ($x) { $nommes[$x] = $n.LocalName } }
$toutesScenes = @(Get-Scenes)
$fixes = @($tousXaml | ForEach-Object { $_.GetAttribute('Tag') } | Where-Object { $_ -and $_ -notlike '{*' })
$connues = @([regex]::Matches([IO.File]::ReadAllText([IO.Path]::Combine($dossierLauncher, 'FenetreLogique.ps1')), "(?m)^    '([a-z0-9-]+)' \{") | ForEach-Object { $_.Groups[1].Value })

Test 'Chaque valeur affichée vise un élément nommé, avec une propriété qu''il possède' {
  $communes = 'Visibility', 'IsEnabled', 'Tag'; $propres = @{ TextBlock = @('Text'); Button = @('Content'); CheckBox = @('IsChecked', 'Content'); RadioButton = @('IsChecked'); ItemsControl = @('ItemsSource'); ProgressBar = @('Value'); ContentControl = @('Width', 'Height') }
  foreach ($s in $toutesScenes) {
    foreach ($cle in (Get-Vue $s.Modele).Keys) {
      $nom, $p = $cle.Split('.'); Vrai $nommes.ContainsKey($nom) "élément $nom"
      Vrai ($communes -contains $p -or ($propres.ContainsKey($nommes[$nom]) -and $propres[$nommes[$nom]] -contains $p)) "$cle sur $($nommes[$nom])"
    }
  }
}
Test 'Chaque bouton demande une action connue, fixe ou venue des données' {
  $demandees = New-Object System.Collections.ArrayList; $demandees.AddRange($fixes)
  foreach ($s in $toutesScenes) { $v = Get-Vue $s.Modele; foreach ($cle in $v.Keys) { if ($cle -like '*.ItemsSource') { foreach ($x in $v[$cle]) { foreach ($p in $x.PSObject.Properties) { if ($p.Name -like 'Action*') { [void]$demandees.Add($p.Value) } } } } elseif ($cle -in 'BoutonGroupes.Tag', 'BoutonAnnuler.Tag') { [void]$demandees.Add($v[$cle]) } } }
  foreach ($a in $demandees | Select-Object -Unique) { Vrai ($connues -contains $a.Split(':')[0]) "action $a" }
  foreach ($b in $tousXaml | Where-Object { $_.LocalName -in 'Button', 'CheckBox', 'RadioButton' }) { Vrai ($b.GetAttribute('Tag') -or $b.GetAttribute('Name', 'http://schemas.microsoft.com/winfx/2006/xaml') -eq 'BoutonGroupes') "bouton sans action : $($b.OuterXml)" }
}
Test 'Listes : valeurs brutes, et chaque champ lié existe' {
  $lies = @([regex]::Matches($texteFenetre + $texteStyle, '\{Binding (\w+)(?:, Mode=OneWay)?\}') | ForEach-Object { $_.Groups[1].Value } | Select-Object -Unique)
  $vus = @{}
  foreach ($s in $toutesScenes) { $v = Get-Vue $s.Modele; foreach ($cle in $v.Keys) { if ($cle -notlike '*.ItemsSource') { continue }; Vrai ($v[$cle] -is [object[]]) $cle; foreach ($x in $v[$cle]) { foreach ($p in $x.PSObject.Properties) { $vus[$p.Name] = 1; Vrai ($p.TypeNameOfValue -in 'System.String', 'System.Boolean', 'System.Double', 'System.Object[]') "$cle $($p.Name) $($p.TypeNameOfValue)" } } } }
  foreach ($l in $lies) { Vrai $vus.ContainsKey($l) "champ $l jamais fourni" }
}
Test 'Ressources : chaque clé demandée existe' {
  $cles = @{}; foreach ($n in $tousXaml + $tousStyle) { $k = $n.GetAttribute('Key', 'http://schemas.microsoft.com/winfx/2006/xaml'); if ($k) { $cles[$k] = 1 } }
  foreach ($x in [regex]::Matches($texteFenetre + $texteStyle, '\{(?:Dynamic|Static)Resource (\w+)\}')) { Vrai $cles.ContainsKey($x.Groups[1].Value) "ressource $($x.Groups[1].Value)" }
  # Dans Style.xaml, StaticResource se lit de haut en bas : la clé doit être définie avant.
  foreach ($x in [regex]::Matches($texteStyle, '\{StaticResource (\w+)\}')) { $def = $texteStyle.IndexOf("x:Key=`"$($x.Groups[1].Value)`""); Vrai ($def -ge 0 -and $def -lt $x.Index) "$($x.Groups[1].Value) utilisé avant sa définition" }
  Vrai (!$texteFenetre.Contains('{StaticResource')) 'Style.xaml est ajouté après la lecture : DynamicResource seulement'
}
Test 'Accessibilité : noms, styles de texte, pas de tiret long' {
  $espace = 'http://schemas.microsoft.com/winfx/2006/xaml'
  foreach ($n in $tousXaml) {
    if ($n.LocalName -eq 'TextBlock' -and $n.ParentNode.LocalName -ne 'StackPanel') { Vrai $n.GetAttribute('Style') "TextBlock sans style : $($n.GetAttribute('Text'))" }
    if ($n.LocalName -in 'CheckBox', 'RadioButton', 'ProgressBar' -and !$n.GetAttribute('Content')) { Vrai $n.GetAttribute('AutomationProperties.Name') "sans nom : $($n.GetAttribute('Name', $espace))" }
    if ($n.LocalName -eq 'Button' -and !$n.GetAttribute('Content') -and $n.HasChildNodes) { Vrai $n.GetAttribute('AutomationProperties.Name') "bouton sans nom : $($n.GetAttribute('Tag'))" }
    foreach ($p in 'Text', 'Content', 'AutomationProperties.Name') { $t = $n.GetAttribute($p); if ($t -and $t -notlike '{*') { Vrai ($t -notmatch "[–—]| [:;?!»]|\w'\w") "typographie : $t" } }
  }
  foreach ($s in $toutesScenes) { $v = Get-Vue $s.Modele; foreach ($cle in $v.Keys) { if ($cle -like '*.Text') { Vrai ($v[$cle] -notmatch '[–—]') "$cle : $($v[$cle])" } } }
}
Test 'Titre de l''accueil : entier dans une fenêtre normale, plus petit dans une fenêtre basse' {
  foreach ($h in 640, 740, 1040) { Egal 150 (Get-HauteurTitre $h) "à $h" }
  Egal 90 (Get-HauteurTitre 530) 'entre les deux'
  foreach ($h in 480, 300, 0) { Egal 72 (Get-HauteurTitre $h) "à $h" }
  Egal 'Viewbox' $nommes['TitreAccueil'] 'le titre'
}
Test 'Contraste des textes : 4,5 au moins sur les fonds sombres et sur les boutons' {
  $lum = { param($h) $c = @(1, 3, 5 | ForEach-Object { $x = [Convert]::ToInt32($h.Substring($_, 2), 16) / 255; if ($x -le 0.03928) { $x / 12.92 } else { [Math]::Pow(($x + 0.055) / 1.055, 2.4) } }); 0.2126 * $c[0] + 0.7152 * $c[1] + 0.0722 * $c[2] }
  $ratio = { param($a, $b) $x = & $lum $a; $y = & $lum $b; ([Math]::Max($x, $y) + 0.05) / ([Math]::Min($x, $y) + 0.05) }
  $couleur = { param($cle) @($tousStyle | Where-Object { $_.GetAttribute('Key', 'http://schemas.microsoft.com/winfx/2006/xaml') -eq $cle })[0].GetAttribute('Color') }
  # Le pire fond : haut d'un panneau, à 88 %, sur le point le plus clair de fond.jpg.
  $fonds = '#151D38', '#363B5A'
  $r = & $ratio (& $couleur 'Encre') '#646270'; Vrai ($r -ge 4.5) "bouton secondaire, posé sur ce fond : $r"
  foreach ($t in @('Encre', 'Doux', 'Bon', 'Alerte', 'Rouge' | ForEach-Object { & $couleur $_ }) + @($tousXaml + $tousStyle | Where-Object { $_.GetAttribute('Key', 'http://schemas.microsoft.com/winfx/2006/xaml') -eq 'AccentTexte' } | ForEach-Object { $_.GetAttribute('Color') })) { foreach ($f in $fonds) { $r = & $ratio $t $f; Vrai ($r -ge 4.5) "$t sur $f : $r" } }
  foreach ($g in $tousXaml + $tousStyle | Where-Object { $_.LocalName -eq 'LinearGradientBrush' -and $_.GetAttribute('Key', 'http://schemas.microsoft.com/winfx/2006/xaml') -notin '', 'Panneau', 'Or', 'OrPlein' }) { foreach ($s in $g.ChildNodes) { $r = & $ratio (& $couleur 'Sombre') $s.GetAttribute('Color'); Vrai ($r -ge 4.5) "texte de bouton sur $($s.GetAttribute('Color')) : $r" } }
}
Test 'La fenêtre ne tue rien et ne garde aucun fichier ouvert' {
  $code = [IO.File]::ReadAllText([IO.Path]::Combine($dossierLauncher, 'Fenetre.ps1')) + [IO.File]::ReadAllText([IO.Path]::Combine($dossierLauncher, 'FenetreLogique.ps1'))
  Vrai ($code -notmatch '\.Kill\(|Stop-Process|taskkill|UriSource') 'ni arrêt forcé, ni image lue par adresse'; Vrai ($code -match "CacheOption = 'OnLoad'" -and $code -match '\$image\.Freeze\(\)' -and $code -match '\$icone\.Freeze\(\)') 'images en mémoire'
  Vrai ($texteFenetre -notmatch 'Source="[^{]' -and $texteStyle -notmatch 'Source="[^{]') 'aucune image dans le XAML'
}
Test 'Barre des tâches : l''icône du jeu, pas celle de PowerShell' {
  if ([IO.Path]::DirectorySeparatorChar -eq '/') { Egal $false (Set-Identite 'Essai.LodFr') 'sans WPF, le launcher s''ouvre quand même' }
  else {
    Add-Type -AssemblyName PresentationFramework
    Egal $true (Set-Identite 'Essai.LodFr')
    $lu = @(''); [void][Windows.Window].Assembly.GetType('Standard.NativeMethods').GetMethod('GetCurrentProcessExplicitAppUserModelID', [Reflection.BindingFlags]'Static,Public,NonPublic').Invoke($null, $lu); Egal 'Essai.LodFr' $lu[0]
  }
  # Windows ne la prend en compte que si elle est donnée avant la première fenêtre.
  $code = [IO.File]::ReadAllText([IO.Path]::Combine($dossierLauncher, 'Fenetre.ps1')); $i = $code.IndexOf('Set-Identite '); Vrai ($i -gt $code.IndexOf('Add-Type -AssemblyName PresentationFramework') -and $i -lt $code.IndexOf('function New-Fenetre')) 'trop tard'
}
Test 'Clic droit et « Épingler » : le nom du jeu, pas PowerShell' {
  if ([IO.Path]::DirectorySeparatorChar -eq '/') { Egal $false (Set-Bouton $null 'Essai.LodFr' 'a' 'b' 'c') 'sans WPF, le launcher s''ouvre quand même' }
  else {
    Add-Type -AssemblyName PresentationFramework, PresentationCore, WindowsBase
    $f = New-Object Windows.Window; Egal $false (Set-Bouton $f 'Essai.LodFr' 'a' 'b' 'c') 'fenêtre pas encore créée'; $p = (New-Object Windows.Interop.WindowInteropHelper $f).EnsureHandle()
    # Ce que Windows lira, relu par l'appel que Set-Bouton vient de déclarer.
    $lire = {
      $tout = [Reflection.BindingFlags]'Static,Instance,Public,NonPublic'
      $magasin = [Windows.Window].Assembly.GetType('MS.Internal.AppModel.IPropertyStore'); $cles = [Windows.Window].Assembly.GetType('MS.Internal.AppModel.PKEY'); $valeurs = [Windows.DependencyObject].Assembly.GetType('MS.Internal.Interop.PROPVARIANT')
      $type = @([AppDomain]::CurrentDomain.GetAssemblies() | Where-Object { $_.GetName().Name -eq 'LodFrBouton' })[-1].GetType('Bouton')
      $a = [object[]]@($p, $magasin.GUID, [IntPtr]::Zero); Egal 0 $type.GetMethod('SHGetPropertyStoreForWindow').Invoke($null, $a); $objet = [Runtime.InteropServices.Marshal]::GetObjectForIUnknown($a[2]); [void][Runtime.InteropServices.Marshal]::Release($a[2])
      foreach ($n in 'ID', 'RelaunchCommand', 'RelaunchDisplayNameResource', 'RelaunchIconResource') { $v = [Activator]::CreateInstance($valeurs); [void]$magasin.GetMethod('GetValue').Invoke($objet, [object[]]@($cles.GetField("AppUserModel_$n", $tout).GetValue($null), $v)); [string]$valeurs.GetMethod('GetValue', $tout).Invoke($v, $null) }
    }
    Egal $true (Set-Bouton $f 'Essai.LodFr' '"C:\L''été\jeu.cmd"' 'Le jeu' 'C:\L''été\i.ico,0'); Egal @('Essai.LodFr', '"C:\L''été\jeu.cmd"', 'Le jeu', 'C:\L''été\i.ico,0') @(& $lire)
    Egal $true (Set-Bouton $f); Egal @('', '', '', '') @(& $lire) 'retiré avant la fermeture'; $f.Close()
  }
}
Test 'Fichiers livrés : images légères, icône multi-tailles, .cmd en ASCII et CRLF' {
  $images = [IO.Path]::Combine($dossierLauncher, 'images'); $poids = 0; foreach ($f in Get-ChildItem -LiteralPath $images -File) { $poids += $f.Length }; Vrai ($poids -gt 0 -and $poids -lt 2MB) "poids $poids"
  $ico = [IO.File]::ReadAllBytes([IO.Path]::Combine($images, 'icone.ico')); Egal 1 ([BitConverter]::ToUInt16($ico, 2)); $tailles = @(for ($i = 0; $i -lt [BitConverter]::ToUInt16($ico, 4); $i++) { [int]$ico[6 + 16 * $i] }); foreach ($t in 0, 16, 32, 48) { Vrai ($tailles -contains $t) "icône $t" }
  $cmd = [IO.File]::ReadAllBytes([IO.Path]::Combine($dossierLauncher, 'Legend of Dragoon FR.cmd')); Egal 0 @($cmd | Where-Object { $_ -gt 126 }).Count
  $t = [Text.Encoding]::ASCII.GetString($cmd); Egal 0 ([regex]::Matches($t, '(?<!\r)\n').Count); Vrai $t.Contains('cd /d "%~dp0"') 'racine'; $n = $t.IndexOf('ren "launcher.nouveau"'); $p = $t.IndexOf('ren "launcher.precedent"'); Vrai ($n -gt 0 -and $p -gt $n -and $t.IndexOf('goto ouvrir') -gt $p) 'le dossier coupé revient avant l''ouverture'
  # « start » ouvrirait une fenêtre PowerShell à part, visible dans la barre des tâches. Sans elle, un refus de l'antivirus reste lisible.
  Vrai ($t -notmatch '(?m)^start ' -and $t -notmatch '-WindowStyle' -and $t -match '-File "launcher\\Fenetre\.ps1" -Relais\r\nif not "%errorlevel%"=="0" pause\r\n') 'ouverture'
  foreach ($f in 'Fenetre.ps1', 'FenetreLogique.ps1', 'tests/Scenes.ps1', 'tests/fausse-tache.ps1', 'tests/Fenetre.Tests.ps1') {
    $o = [IO.File]::ReadAllBytes([IO.Path]::Combine($dossierLauncher, $f)); Egal @(239, 187, 191) @([int]$o[0], [int]$o[1], [int]$o[2]) $f
    $erreurs = $null; [void][Management.Automation.Language.Parser]::ParseFile([IO.Path]::Combine($dossierLauncher, $f), [ref]$null, [ref]$erreurs); Egal 0 $erreurs.Count $f
  }
}
