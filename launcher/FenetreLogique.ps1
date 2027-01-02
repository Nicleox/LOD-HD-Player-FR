# Ce que la fenêtre sait et décide, sans WPF : tout se teste sous Linux. Fenetre.ps1 ne fait qu'afficher et exécuter.
#   New-Modele        l'état de la fenêtre
#   Invoke-Action     un clic : change le modèle et rend les effets à exécuter
#   Receive-Evenement une ligne du suivi d'une tâche
#   Complete-Tache    la fin d'une tâche
#   Get-Vue           ce qu'il faut afficher : « Element.Propriete » = valeur
# Demande noyau/Commun.ps1.

# Sans identité à lui, le launcher est rangé avec PowerShell dans la barre des tâches, et en porte l'icône.
# WPF a déjà l'appel qu'il faut : rien à compiler, aucun fichier temporaire. S'il manque un jour, seule l'icône change.
function Set-Identite([string]$Id) {
  try {
    $appel = [Windows.Window].Assembly.GetType('Standard.NativeMethods', $true).GetMethod('SetCurrentProcessExplicitAppUserModelID', [Reflection.BindingFlags]'Static,Public,NonPublic')
    [void]$appel.Invoke($null, @($Id))
    return $true
  } catch { return $false }
}
# L'identité n'a pas de nom : au clic droit, Windows écrit encore « Windows PowerShell », et « Épingler » garde PowerShell. La fenêtre donne donc son nom, son icône et de quoi la rouvrir.
# WPF sait remplir ces réponses, pas les ouvrir : un seul appel à déclarer, en mémoire. Sans commande, tout est retiré : Windows le demande avant la fermeture.
function Set-Bouton($Fenetre, [string]$Id, [string]$Commande, [string]$Nom, [string]$Icone) {
  $adresse = [IntPtr]::Zero
  try {
    $poignee = (New-Object Windows.Interop.WindowInteropHelper $Fenetre).Handle
    $wpf = [Windows.Window].Assembly
    $cles = $wpf.GetType('MS.Internal.AppModel.PKEY', $true); $magasin = $wpf.GetType('MS.Internal.AppModel.IPropertyStore', $true)
    $valeurs = [Windows.DependencyObject].Assembly.GetType('MS.Internal.Interop.PROPVARIANT', $true)
    $type = [Reflection.Emit.AssemblyBuilder]::DefineDynamicAssembly((New-Object Reflection.AssemblyName 'LodFrBouton'), 'Run').DefineDynamicModule('LodFrBouton').DefineType('Bouton', 'Public')
    $appel = $type.DefinePInvokeMethod('SHGetPropertyStoreForWindow', 'shell32.dll', 'Public,Static,PinvokeImpl', 'Standard', [int], [Type[]]@([IntPtr], [Guid].MakeByRefType(), [IntPtr].MakeByRefType()), 'Winapi', 'Unicode')
    $appel.SetImplementationFlags('PreserveSig')
    $a = [object[]]@($poignee, $magasin.GUID, $adresse)
    $code = $type.CreateType().GetMethod('SHGetPropertyStoreForWindow').Invoke($null, $a); $adresse = $a[2]
    if ($code -ne 0) { return $false }
    $objet = [Runtime.InteropServices.Marshal]::GetObjectForIUnknown($adresse)
    # Windows relit le bouton à chaque écriture : l'identité en dernier, quand le reste est là.
    foreach ($p in @('RelaunchCommand', $Commande), @('RelaunchDisplayNameResource', $Nom), @('RelaunchIconResource', $Icone), @('ID', $Id)) {
      $v = [Activator]::CreateInstance($valeurs)
      if ($Commande) { [void]$valeurs.GetMethod('SetValue', [Type[]]@([string])).Invoke($v, [object[]]@($p[1])) }
      [void]$magasin.GetMethod('SetValue').Invoke($objet, [object[]]@($cles.GetField('AppUserModel_' + $p[0], [Reflection.BindingFlags]'Static,Public,NonPublic').GetValue($null), $v))
      $v.Dispose()
    }
    return $true
  } catch { return $false } finally { if ($adresse -ne [IntPtr]::Zero) { [void][Runtime.InteropServices.Marshal]::Release($adresse) } }
}

$script:PageProjet = 'https://github.com/Nicleox/LOD-HD-Player-FR'
$script:Go = [double]1000000000
# Place demandée : archives téléchargées plus dossiers dépliés, arrondi au-dessus.
$script:PlaceBase = [long](10 * $script:Go)
# Le pack est pris fichier par fichier : la place des 12 groupes, rien de plus.
$script:Place4K = [long](18 * $script:Go)
# Le ZIP entier, seulement quand il faut le télécharger à la main.
$script:OctetsZip4K = [long]17373067734
$script:Groupes4K = @(
  @{ Id = 'decors'; Nom = 'Lieux et villes'; Texte = 'Les décors de toutes les régions.' }
  @{ Id = 'arenes'; Nom = 'Arènes de combat'; Texte = 'Le fond des combats.' }
  @{ Id = 'monde'; Nom = 'Carte du monde'; Texte = 'Le relief et les routes.' }
  @{ Id = 'terrain'; Nom = 'Effets dans les lieux'; Texte = 'Eau, feu, fumée, lumière.' }
  @{ Id = 'reperes'; Nom = 'Repères'; Texte = 'Flèches et points de sauvegarde.' }
  @{ Id = 'personnages'; Nom = 'Personnages et ennemis'; Texte = 'Ceux qui n''ont pas encore de modèle HD.' }
  @{ Id = 'menus'; Nom = 'Menus et dialogues'; Texte = 'Parchemin, portraits, écriture.' }
  @{ Id = 'combats'; Nom = 'Affichage des combats'; Texte = 'Portraits, icônes, chiffres.' }
  @{ Id = 'sorts'; Nom = 'Sorts'; Texte = 'La magie pendant les combats.' }
  @{ Id = 'boss'; Nom = 'Attaques des boss'; Texte = 'Les effets des grands combats.' }
  @{ Id = 'ecran'; Nom = 'Effets d''écran'; Texte = 'Transitions et enchaînements de coups.' }
  @{ Id = 'titre'; Nom = 'Image de titre'; Texte = 'Le premier écran du jeu.' }
)
# Les vidéos des 4 disques, dans l'ordre et avec les noms de cinematiques/liste.json. Pas de titre : il raconterait l'histoire.
$script:Videos = @(
  @{ Disque = 1; Noms = 'DEMOH', 'OPENH', 'WAR1H', 'DEMO2' }
  @{ Disque = 2; Noms = 'TVRH', 'GOAST', 'ROZEH' }
  @{ Disque = 3; Noms = 'TREEH', 'WAR2H', 'BLACKH', 'DRAGON1', 'DENIN', 'DENIN2', 'DRAGON2', 'DEIASH' }
  @{ Disque = 4; Noms = 'MOONH', 'ENDING1H', 'ENDING2H' }
)
# Ces tâches ne prennent pas le bandeau du bas.
$script:TachesDiscretes = 'etat', 'chercher-disques', 'chercher-reprise', 'chercher-maj', 'regler'
$script:TitresTaches = @{
  'installer' = 'Installation'; 'jouer' = 'Le jeu est ouvert'; 'verifier' = 'Contrôle des fichiers'; 'mettre-a-jour' = 'Mise à jour'; 'revenir' = 'Retour à la version précédente'
  'pack4k' = 'Décors 4K'; 'pack4k-retirer' = 'Retrait des décors 4K'; 'cinematiques-preparer' = 'Préparation des outils vidéo'; 'cinematiques' = 'Amélioration des vidéos'; 'cinematiques-telecharger' = 'Cinématiques HD'
}

# ---- Textes ----

# Hauteur du titre dessiné de l'accueil : dans une fenêtre basse il rétrécit, pour que Jouer et les réglages restent en vue.
function Get-HauteurTitre([double]$Fenetre) { return [Math]::Max(72, [Math]::Min(150, $Fenetre - 440)) }

function Format-Nombre([double]$Valeur, [int]$Decimales = 0) { return $Valeur.ToString('F' + $Decimales, [Globalization.CultureInfo]::InvariantCulture).Replace('.', ',') }

# 2 190 plutôt que 2190.
function Format-Entier([double]$Valeur) { return [regex]::Replace((Format-Nombre $Valeur), '(?<=\d)(?=(\d{3})+$)', ' ') }

# Garde la fin d'un chemin trop long : c'est le dossier choisi qui compte.
function Format-Chemin([string]$Chemin, [int]$Max = 84) {
  if ($Chemin.Length -le $Max) { return $Chemin }
  $fin = $Chemin.Substring($Chemin.Length - $Max + 4)
  $coupe = $fin.IndexOfAny([char[]]'\/')
  if ($coupe -ge 0 -and $coupe -lt $fin.Length - 1) { $fin = $fin.Substring($coupe + 1) }
  return $Chemin.Substring(0, 3) + [char]0x2026 + $(if ($Chemin.Contains('\')) { '\' } else { '/' }) + $fin
}

# 1 Go = 1 000 000 000 octets, comme dans les messages du noyau.
function Format-Octets([double]$Octets) {
  if ($Octets -ge $script:Go) { $v = $Octets / $script:Go; return (Format-Nombre $v $(if ($v -lt 10) { 1 } else { 0 })) + ' Go' }
  if ($Octets -ge 1000000) { return (Format-Nombre ($Octets / 1000000)) + ' Mo' }
  if ($Octets -ge 1000) { return (Format-Nombre ($Octets / 1000)) + ' Ko' }
  return (Format-Nombre $Octets) + ' o'
}

function Format-Debit([double]$Debit) {
  if ($Debit -ge 1000000) { return (Format-Nombre ($Debit / 1000000) 1) + ' Mo/s' }
  return (Format-Nombre ([Math]::Max(0, $Debit) / 1000)) + ' Ko/s'
}

function Format-Duree($Secondes) {
  if ($null -eq $Secondes) { return '' }
  $s = [double]$Secondes
  if ($s -lt 60) { return 'moins d''une minute' }
  $minutes = [long][Math]::Ceiling($s / 60)
  if ($minutes -lt 60) { return "environ $minutes min" }
  $heures = [long][Math]::Floor($minutes / 60)
  if ($heures -ge 48) { return "environ $([long][Math]::Round($heures / 24)) jours" }
  if ($heures -ge 10) { return "environ $([long][Math]::Round($minutes / 60)) h" }
  return 'environ {0} h {1:00}' -f $heures, ($minutes % 60)
}

# En français, 0 et 1 sont au singulier.
function Format-Compte([int]$N, [string]$Un, [string]$Plusieurs) { return "$N " + $(if ($N -lt 2) { $Un } else { $Plusieurs }) }

# Espaces insécables : la ponctuation et les unités ne passent pas seules à la ligne.
function Format-Typo([string]$Texte) {
  $t = [regex]::Replace($Texte, "(?<=\p{L})'(?=\p{L})", [string][char]0x2019)
  $t = [regex]::Replace($t, ' (?=[:;?!»])', [string][char]0xA0)
  $t = [regex]::Replace($t, '(?<=«) ', [string][char]0xA0)
  return [regex]::Replace($t, '(?<=\d) (?=%|\d{3}\b|(?:Go|Mo|Ko|o|min|h|jours|vidéos?|images)\b)', [string][char]0xA0)
}

# ---- Lancer un programme ----

# Une ligne de commande que Windows redécoupe à l'identique : guillemets, espaces, barre oblique finale.
function ConvertTo-LigneCommande([string[]]$Arguments) {
  $morceaux = foreach ($a in $Arguments) {
    if ($a -ne '' -and $a -notmatch '[\s"]') { $a; continue }
    '"' + [regex]::Replace([regex]::Replace($a, '(\\*)"', '$1$1\"'), '(\\+)$', '$1$1') + '"'
  }
  return @($morceaux) -join ' '
}

function Get-ArgumentsTache($Chemins, $Tache) {
  $a = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', [IO.Path]::Combine($Chemins.Launcher, 'Tache.ps1'), '-Racine', $Chemins.Racine, '-Action', $Tache.Action)
  if ($null -ne $Tache.Demande) { $a += @('-Demande', $Tache.FichierDemande) }
  return , [string[]]($a + @('-Suivi', $Tache.Suivi))
}

# Démarre un processus sans console visible, dans la racine : launcher/ doit rester libre pour être remplacé.
function Start-Cache($Chemins, [string[]]$Arguments, [string]$Programme = [Diagnostics.Process]::GetCurrentProcess().MainModule.FileName) {
  $info = New-Object Diagnostics.ProcessStartInfo
  $info.FileName = $Programme
  $info.Arguments = ConvertTo-LigneCommande $Arguments
  $info.WorkingDirectory = $Chemins.Racine
  $info.UseShellExecute = $false
  $info.CreateNoWindow = $true
  return [Diagnostics.Process]::Start($info)
}

function Start-TacheFenetre($Chemins, $Tache) {
  New-Dossier $Chemins.Journaux
  $base = [IO.Path]::Combine($Chemins.Journaux, [DateTime]::Now.ToString('yyyyMMdd-HHmmss-fff') + '-' + $Tache.Action)
  $Tache.Suivi = $base + '.jsonl'
  # Garde la dernière demande d'installation sous un nom fixe, pour proposer de reprendre.
  $Tache.FichierDemande = if ($Tache.Action -eq 'installer') { [IO.Path]::Combine($Chemins.Journaux, 'installer.demande.json') } else { $base + '.demande.json' }
  if ($null -ne $Tache.Demande) { Write-Json $Tache.FichierDemande $Tache.Demande }
  $Tache.Processus = Start-Cache $Chemins (Get-ArgumentsTache $Chemins $Tache)
}

function Request-Annulation($Tache) { if ($Tache.Suivi) { [IO.File]::WriteAllText($Tache.Suivi + '.annuler', '') } }

# Avance toutes les tâches : lit leur suivi, puis termine celles dont le processus est fini. Rend les effets, et Change si l'écran doit suivre.
function Update-Taches($Chemins, $M) {
  $effets = New-Object System.Collections.ArrayList; $change = $false
  foreach ($t in @($M.Taches.ToArray())) {
    if (!$t.Processus) { continue }
    # Lu avant le suivi : tout ce que la tâche a écrit avant de finir sera vu.
    $fini = $t.Processus.HasExited
    do {
      $lu = Read-Suivi $t.Suivi $t.Position; $avance = $lu.Position -ne $t.Position; $t.Position = $lu.Position
      foreach ($e in $lu.Evenements) { $change = $true; foreach ($x in @(Receive-Evenement $M $t $e)) { if ($x) { [void]$effets.Add($x) } } }
    } while ($avance)
    if (!$fini -and $t.JeuDepuis -and !$t.Reduit -and (Test-FenetreJeu $t)) { $t.Reduit = $true; $change = $true; [void]$effets.Add((New-Effet 'reduire')) }
    if ($fini) {
      $change = $true; $t.Processus.Dispose()
      foreach ($x in @(Complete-Tache $M $t)) { if ($x) { [void]$effets.Add($x) } }
      Clear-Suivi $Chemins $t
    }
  }
  return @{ Effets = [object[]]$effets.ToArray(); Change = $change }
}

# Efface les petits fichiers d'une tâche discrète réussie, et ne garde que les 30 derniers suivis des autres.
function Clear-Suivi($Chemins, $Tache = $null) {
  try {
    if ($Tache -and $Tache.Discrete -and (Get-Champ $Tache.Fin 'type') -eq 'fin') { foreach ($f in $Tache.Suivi, ($Tache.Suivi + '.annuler'), $Tache.FichierDemande) { if ($f) { [IO.File]::Delete($f) } } }
    if (![IO.Directory]::Exists($Chemins.Journaux)) { return }
    $anciens = @([IO.Directory]::GetFiles($Chemins.Journaux) | Where-Object { [IO.Path]::GetFileName($_) -match '^\d{8}-\d{6}-\d{3}-.*\.(jsonl|jsonl\.annuler|demande\.json)$' } | Sort-Object -Descending)
    foreach ($f in @($anciens | Select-Object -Skip 60)) { [IO.File]::Delete($f) }
  } catch [IO.IOException], [UnauthorizedAccessException] { }
}

# ---- Lecture du suivi ----

# Rend les nouvelles lignes complètes. La tâche écrit pendant qu'on lit : la dernière ligne peut être coupée, elle attend le passage suivant.
function Read-Suivi([string]$Chemin, [long]$Position) {
  $rien = @{ Position = $Position; Evenements = [object[]]@() }
  if (![IO.File]::Exists($Chemin)) { return $rien }
  try { $flux = New-Object IO.FileStream($Chemin, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete)) } catch [IO.IOException] { return $rien }
  try {
    if ($flux.Length -le $Position) { return $rien }
    [void]$flux.Seek($Position, [IO.SeekOrigin]::Begin)
    $tampon = New-Object byte[] ([int][Math]::Min($flux.Length - $Position, 4194304))
    $lus = 0
    while ($lus -lt $tampon.Length -and ($n = $flux.Read($tampon, $lus, $tampon.Length - $lus)) -gt 0) { $lus += $n }
  } finally { $flux.Dispose() }
  $fin = if ($lus) { [Array]::LastIndexOf($tampon, [byte]10, $lus - 1) } else { -1 }
  if ($fin -lt 0) { return $rien }
  $evenements = New-Object System.Collections.ArrayList
  foreach ($ligne in [Text.Encoding]::UTF8.GetString($tampon, 0, $fin + 1).Split("`n")) {
    if (!$ligne.Trim()) { continue }
    try { $e = ConvertFrom-Json -InputObject $ligne } catch { continue }
    if (Get-Champ $e 'type') { [void]$evenements.Add($e) }
  }
  return @{ Position = $Position + $fin + 1; Evenements = [object[]]$evenements.ToArray() }
}

# ---- Modèle ----

# Le pack s'installe en entier. Les cases disent seulement ce que le jeu affiche.
function Get-TousGroupes { return , [object[]]@($script:Groupes4K | ForEach-Object { $_.Id }) }
function Get-ReglagesDefaut { return @{ schema = 1; mode = 'hd'; formesRondes = $true; effetsHD = $true; pack4k = @{ actif = $true; groupes = [object[]]@($script:Groupes4K | ForEach-Object { $_.Id }) }; videosHD = $true; chercherMaj = $true } }

# Recopie des réglages lus en JSON, sans rien supposer de leur contenu.
function ConvertTo-Reglages($Source) {
  $r = Get-ReglagesDefaut
  if ($null -eq $Source) { return $r }
  if ((Get-Champ $Source 'mode') -eq 'origine') { $r.mode = 'origine' }
  foreach ($nom in 'formesRondes', 'effetsHD', 'videosHD', 'chercherMaj') { $v = Get-Champ $Source $nom; if ($v -is [bool]) { $r[$nom] = $v } }
  $p = Get-Champ $Source 'pack4k'
  $v = Get-Champ $p 'actif'; if ($v -is [bool]) { $r.pack4k.actif = $v }
  # Une liste vide est un choix, mais PowerShell la rend comme une valeur absente : la valeur de départ se donne ici.
  $g = @(Get-Champ $p 'groupes' $r.pack4k.groupes)
  $r.pack4k.groupes = [object[]]@($script:Groupes4K | ForEach-Object { $_.Id } | Where-Object { $g -contains $_ })
  return $r
}

function New-Modele {
  return @{
    Page = 'chargement'; Etat = $null; Reglages = (Get-ReglagesDefaut); Taches = (New-Object System.Collections.ArrayList)
    Dossier = $null; Disques = $null; DisquesErreur = $null; Reprise = $null; DerniereDemande = $null
    Option4K = $false; Raccourci = $true; Archive = $null; PlaceLibre = $null
    ErreurInstallation = $null; NotesInstallation = @(); DemandeInstallation = $null
    Composants = $null; ErreurMaj = $null; Version = ''; Journal = $null
    Choix = $null; Dialogue = $null; Volet = $false; Avis = $null; Requis = $null
    JouerApres = $false; ReglerApres = $false; FermerApres = $false; NoteMaj = ''; Rapport = $false
  }
}

function New-Effet([string]$Type, $Valeur = $null, $Demande = $null) { return @{ Type = $Type; Valeur = $Valeur; Demande = $Demande } }

# Inscrit une tâche dans le modèle et rend l'effet qui la démarre.
function Add-Tache($M, [string]$Action, $Demande = $null) {
  $t = @{
    Action = $Action; Demande = $Demande; Discrete = ($script:TachesDiscretes -contains $Action); Suivi = $null; FichierDemande = $null; Position = [long]0; Processus = $null
    Etape = $null; Progres = $null; Info = ''; Notes = @(); Fin = $null; Jeu = $null; JeuDepuis = $null; Reduit = $false; Annulation = $false; AnnulationDepuis = $null; Relecture = $false
  }
  if (!$t.Discrete) { $M.Requis = $null; $M.Journal = $null }
  [void]$M.Taches.Add($t)
  return New-Effet 'tache' $t
}

# Relit l'installation après une tâche, sans changer de page ni déranger si ça échoue.
function Add-Relecture($M) { $e = Add-Tache $M 'etat'; $e.Valeur.Relecture = $true; return $e }

# Propose de reprendre la dernière installation si celle-ci est incomplète. Une tâche regarde si les images sont là : un serveur éteint bloquerait la fenêtre.
function Add-Reprise($M) {
  if ((Test-Installe $M) -or $M.Reprise -or !$M.DerniereDemande -or (Test-EnCours $M 'chercher-reprise')) { return }
  return Add-Tache $M 'chercher-reprise' @{ disques = [object[]]@($M.DerniereDemande.disques) }
}

function Get-Travail($M) { foreach ($t in $M.Taches) { if (!$t.Discrete) { return $t } }; return $null }
function Test-EnCours($M, [string]$Action) { foreach ($t in $M.Taches) { if ($t.Action -eq $Action) { return $true } }; return $false }
function Test-Installe($M) { return [bool](Get-Champ $M.Etat 'installe' $false) }
function Get-Pack4K($M) {
  $p = Get-Champ $M.Etat 'pack4k'
  $n = @(Get-Champ $p 'nouveaux' @())
  return @{ Present = [bool](Get-Champ $p 'present' $false); Complet = [bool](Get-Champ $p 'complet' $false); Nouveaux = @($script:Groupes4K | Where-Object { $n -contains $_.Id } | ForEach-Object { $_.Nom }) }
}
# « Ajouter » ne demande que les nouvelles parties : les fichiers des autres ne sont ni relus ni remplacés.
function Get-GroupesAPrendre($M) { $n = @(Get-Champ (Get-Champ $M.Etat 'pack4k') 'nouveaux' @()); if ($n.Count) { return , [object[]]$n }; return , (Get-TousGroupes) }
function Get-VideosFaites($M) { return , [object[]]@(@(Get-Champ $M.Etat 'videos' @()) | Where-Object { $_ } | ForEach-Object { ([string]$_ -replace '(?i)\.mp4$', '').ToUpperInvariant() }) }
function Get-VideosRestantes($M) { $faites = Get-VideosFaites $M; return , [object[]]@($script:Videos | ForEach-Object { $_.Noms } | Where-Object { $faites -notcontains $_ }) }
function Get-VideosChoisies($M) { $r = Get-VideosRestantes $M; if ($null -eq $M.Choix) { return , $r }; return , [object[]]@($r | Where-Object { $M.Choix -contains $_ }) }

# Les numéros affichés dans la page, pas les noms des fichiers : « Cinématiques 5, 6 et 7 ».
function Format-Cinematiques([string[]]$Noms) {
  $toutes = @($script:Videos | ForEach-Object { $_.Noms }); $n = @($Noms | ForEach-Object { [Array]::IndexOf($toutes, $_) + 1 })
  if ($n.Count -eq 1) { return "Cinématique $($n[0])" }
  return "Cinématiques $(@($n | Select-Object -SkipLast 1) -join ', ') et $($n[-1])"
}

# Le pack des vidéos déjà faites. Restantes : combien il peut encore en donner. Choisies : celles qui sont cochées, et leur taille à télécharger.
function Get-Pretes($M) {
  $p = Get-Champ $M.Etat 'videosPretes'; $tailles = @{}
  foreach ($x in @(Get-Champ $p 'videos' @())) { if ($x) { $tailles[[string](Get-Champ $x 'nom')] = [double](Get-Champ $x 'octets' 0) } }
  $choisies = [object[]]@(Get-VideosChoisies $M | ForEach-Object { $_ } | Where-Object { $tailles.ContainsKey($_) })
  $octets = [double]0; foreach ($n in $choisies) { $octets += $tailles[$n] }
  $restantes = $tailles.Count
  # Le pack n'a plus rien pour ce qui manque : seule la carte graphique peut le faire.
  $utile = $restantes -or !(Get-VideosRestantes $M).Count
  return @{ Disponible = [bool]((Get-Champ $p 'disponible' $false) -and $utile); Restantes = $restantes; Total = [double](Get-Champ $p 'octets' 0); Choisies = $choisies; Octets = $octets }
}

function New-Bouton([string]$Texte, [string]$Action, [string]$Genre = '') { return @{ Texte = $Texte; Action = $Action; Genre = $Genre } }
# Echap et la croix font la même chose que $Fermer.
function New-Dialogue([string]$Titre, [string]$Texte, [string]$Aide, [object[]]$Boutons, [object[]]$Liste = @(), [string]$Fermer = 'dialogue-fermer') {
  return @{ Titre = $Titre; Texte = $Texte; Aide = $Aide; Boutons = $Boutons; Liste = $Liste; Fermer = $Fermer; Numeros = $false }
}

function Set-Etat($M, $Etat) {
  $M.Etat = $Etat
  # Un réglage en cours d'enregistrement est plus récent que ce qui vient d'être lu.
  if (!(Test-EnCours $M 'regler')) { $M.Reglages = ConvertTo-Reglages (Get-Champ $Etat 'reglages') }
  # Le noyau peut découvrir qu'il manque des fichiers : seule l'installation les remet.
  if (!(Test-Installe $M) -and $M.Page -notin 'chargement', 'disques', 'options', 'installation') { $M.Page = 'disques' }
}

# La page où il est logique d'être d'après l'installation.
function Set-PageDepart($M) { $M.Page = if (Test-Installe $M) { 'accueil' } else { 'disques' } }

# Les 4 chemins, du disque 1 au disque 4, ou $null s'il en manque un.
function Get-CheminsDisques($M) {
  $trouves = @(Get-Champ $M.Disques 'disques' @())
  $chemins = @(foreach ($n in 1..4) { $d = @($trouves | Where-Object { (Get-Champ $_ 'numero') -eq $n }); if ($d.Count) { [string](Get-Champ $d[0] 'chemin') } })
  if ($chemins.Count -ne 4) { return $null }
  return , [object[]]$chemins
}

function Get-DemandeInstallation($M) {
  $choisi = [bool]$M.Option4K
  return @{ disques = [object[]](Get-CheminsDisques $M); pack4k = @{ choisi = $choisi; archive = $(if ($choisi) { $M.Archive } else { $null }); groupes = (Get-TousGroupes) }; raccourci = [bool]$M.Raccourci }
}

# Le même calcul que l'installation : ce qui est déjà en place ou téléchargé n'est pas compté. Les nombres du README si le noyau ne sait pas.
function Get-PlaceBaseDemandee($M) {
  $octets = Get-Champ (Get-Champ $M.Etat 'place') 'base'
  $total = [long]$(if ($null -eq $octets) { $script:PlaceBase } else { $octets })
  # Une image dans OneDrive ou derrière un lien est d'abord copiée.
  if (!(Get-Champ $M.Etat 'disques' $false)) { foreach ($d in @(Get-Champ $M.Disques 'disques' @())) { if (Get-Champ $d 'copie' $false) { $total += [long](Get-Champ $d 'octets' 0) } } }
  return $total
}
function Get-PlaceDemandee($M) {
  $base = Get-PlaceBaseDemandee $M
  if (!$M.Option4K) { return $base }
  $octets = Get-Champ (Get-Champ $M.Etat 'place') 'pack4k'
  return $base + [long]$(if ($null -eq $octets) { $script:Place4K } else { $octets })
}
# Un besoin s'affiche au dixième de Go au-dessus : arrondi en dessous, il semblerait suffire.
function Format-Besoin([long]$Octets) { return Format-Octets ([Math]::Ceiling($Octets / 1e8) * 1e8) }

# ---- Clics ----

function Invoke-Action($M, [string]$Action, $Valeur = $null) {
  $nom = $Action; $param = $null
  $i = $Action.IndexOf(':'); if ($i -gt 0) { $nom = $Action.Substring(0, $i); $param = $Action.Substring($i + 1) }
  $travail = Get-Travail $M
  $jeu = ($travail -and $travail.Action -eq 'jouer')
  switch -CaseSensitive ($nom) {
    'page' {
      if (!(Test-Installe $M) -and $param -notin 'disques', 'options') { return }
      if ($param -eq 'options' -and $null -eq (Get-CheminsDisques $M)) { return }
      if ($M.Page -eq 'installation' -and $travail) { return }
      $M.Page = $param; $M.Volet = $false; $M.Rapport = $false
      if ($param -eq 'options') {
        # Une installation arrêtée a déjà posé une partie : la place demandée a baissé.
        $relire = [bool]$M.ErreurInstallation; $M.ErreurInstallation = $null
        if ($relire) { return @((New-Effet 'place'), (Add-Relecture $M)) }
        return New-Effet 'place'
      }
      if ($param -eq 'maj' -and $null -eq $M.Composants -and !(Test-EnCours $M 'chercher-maj')) { return Add-Tache $M 'chercher-maj' }
    }
    'reduire' { return New-Effet 'reduire' }
    'agrandir' { return New-Effet 'agrandir' }
    'fermer' {
      if ($M.FermerApres) { return }
      if ($jeu -or !$travail) { return New-Effet 'fermer' }
      $M.Dialogue = New-Dialogue 'Arrêter et fermer ?' "En cours : $($script:TitresTaches[$travail.Action])." 'Ce qui est déjà téléchargé ou terminé est gardé. Tu pourras reprendre plus tard.' @((New-Bouton 'Arrêter et fermer' 'fermer-annuler' 'danger'), (New-Bouton 'Continuer' 'dialogue-fermer' 'principal'))
    }
    'fermer-annuler' {
      $M.Dialogue = $null
      if (!$travail) { return New-Effet 'fermer' }
      $M.FermerApres = $true; $travail.Annulation = $true; $travail.AnnulationDepuis = [DateTime]::UtcNow
      return New-Effet 'annuler' $travail
    }
    'fermer-sans-attendre' { return New-Effet 'fermer' }
    'dialogue-fermer' { $M.Dialogue = $null; $M.Requis = $null }
    'volet' { $M.Volet = $true }
    'volet-fermer' { $M.Volet = $false }
    'echap' {
      if ($M.Dialogue) { return Invoke-Action $M $M.Dialogue.Fermer }
      $M.Volet = $false
    }

    # Disques et installation
    'choisir-dossier' { return New-Effet 'choisir-dossier' $M.Dossier }
    'dossier-choisi' {
      if (!$Valeur -or $M.Page -ne 'disques' -or (Test-EnCours $M 'chercher-disques')) { return }
      $M.Dossier = [string]$Valeur; $M.Disques = $null; $M.DisquesErreur = $null
      return Add-Tache $M 'chercher-disques' @{ dossier = $M.Dossier }
    }
    'place' { if ($M.Page -eq 'options') { return New-Effet 'place' } }
    'option' { if ($param -eq 'pack4k') { $M.Option4K = !$M.Option4K } elseif ($param -eq 'raccourci') { $M.Raccourci = !$M.Raccourci } }
    'reprendre-installation' {
      if (!$M.Reprise -or $travail) { return }
      $M.DemandeInstallation = $M.Reprise; $M.Option4K = [bool](Get-Champ (Get-Champ $M.Reprise 'pack4k') 'choisi' $false)
      # Sans les disques, « Changer les choix » ne ferait rien si cette installation s'arrête.
      $n = 0; $M.Disques = [pscustomobject]@{ disques = @($M.Reprise.disques | ForEach-Object { $n++; [pscustomobject]@{ numero = $n; chemin = [string]$_ } }); manquants = @(); problemes = @() }
      return Start-Installation $M
    }
    'installer' {
      if ($travail) { return }
      # Reprendre garde la même demande. Depuis les options, on la refait.
      if ($M.Page -eq 'options') { if ($null -eq (Get-CheminsDisques $M)) { return }; $M.DemandeInstallation = Get-DemandeInstallation $M }
      if (!$M.DemandeInstallation) { return }
      return Start-Installation $M
    }
    'annuler' {
      if (!$travail -or $jeu -or $travail.Annulation) { return }
      $travail.Annulation = $true; $travail.AnnulationDepuis = [DateTime]::UtcNow
      return New-Effet 'annuler' $travail
    }

    # Accueil
    'jouer' {
      if (!(Test-Installe $M) -or $travail -or $M.JouerApres) { return }
      # Un réglage part juste avant : le jeu doit démarrer avec lui.
      if ((Test-EnCours $M 'regler') -or $M.ReglerApres) { $M.JouerApres = $true; return }
      return Add-Tache $M 'jouer' @{ mode = $M.Reglages.mode }
    }
    'reglage' {
      if ($travail) { return }
      switch ($param) {
        'mode' { $M.Reglages.mode = if ($M.Reglages.mode -eq 'hd') { 'origine' } else { 'hd' } }
        'pack4k' { if (!(Get-Pack4K $M).Present) { return }; $M.Reglages.pack4k.actif = !$M.Reglages.pack4k.actif }
        { $_ -in 'formesRondes', 'effetsHD', 'videosHD', 'chercherMaj' } { $M.Reglages[$param] = !$M.Reglages[$param] }
        default { return }
      }
      return Save-Reglages $M
    }
    'groupe' {
      if ($travail) { return }
      $actifs = @($M.Reglages.pack4k.groupes)
      $M.Reglages.pack4k.groupes = [object[]]@($script:Groupes4K | ForEach-Object { $_.Id } | Where-Object { if ($_ -eq $param) { $actifs -notcontains $_ } else { $actifs -contains $_ } })
      return Save-Reglages $M
    }

    # Mises à jour
    'chercher-maj' { if (!(Test-EnCours $M 'chercher-maj')) { $M.ErreurMaj = $null; return Add-Tache $M 'chercher-maj' } }
    'maj' { if (!$travail -and $param) { return Add-Tache $M 'mettre-a-jour' @{ composants = [object[]]$param.Split(',') } } }
    'revenir' {
      if ($travail -or !(Get-Champ $M.Etat 'precedent')) { return }
      $M.Dialogue = New-Dialogue 'Revenir à la version précédente ?' 'Le jeu et les modèles HD repassent à la version d''avant.' 'Tes parties ne bougent pas, elles restent telles qu''elles sont.' @((New-Bouton 'Annuler' 'dialogue-fermer'), (New-Bouton 'Revenir en arrière' 'revenir-oui' 'principal'))
    }
    'revenir-oui' { $M.Dialogue = $null; if (!$travail) { return Add-Tache $M 'revenir' } }
    'page-composant' {
      foreach ($c in @($M.Composants)) { if ((Get-Champ $c 'id') -eq $param) { return New-Effet 'ouvrir-adresse' (Get-Champ $c 'page') } }
    }

    # Décors 4K
    'pack4k-installer' { if (!$travail) { return Add-Tache $M 'pack4k' @{ archive = $M.Archive; groupes = (Get-GroupesAPrendre $M) } } }
    'pack4k-fichier' { if (!$travail) { return New-Effet 'choisir-fichier' } }
    'fichier-ouvrir-page' { if ($M.Requis) { $M.Requis.Ouvert = $true; Set-DialogueRequis $M; return New-Effet 'ouvrir-adresse' $M.Requis.Url } }
    'fichier-choisir' { return New-Effet 'choisir-fichier' }
    'fichier-choisi' {
      # $Valeur : @{ Chemin; Octets }
      if (!$Valeur -or $travail) { return }
      $attendu = if ($M.Requis) { [long]$M.Requis.Octets } else { $script:OctetsZip4K }
      if ($attendu -gt 0 -and [long]$Valeur.Octets -ne $attendu) {
        $texte = "Ce fichier fait $(Format-Octets $Valeur.Octets), il devrait faire $(Format-Octets $attendu)."
        $M.Dialogue = New-Dialogue 'Ce n''est pas le bon fichier' $texte 'Le téléchargement n''est peut-être pas fini. Attends la fin, puis choisis le fichier ZIP, sans le décompresser.' @((New-Bouton 'Annuler' 'dialogue-fermer'), (New-Bouton 'Choisir un autre fichier' 'fichier-choisir' 'principal'))
        return
      }
      $M.Dialogue = $null; $M.Archive = [string]$Valeur.Chemin; $origine = if ($M.Requis) { $M.Requis.Action } else { 'pack4k' }; $M.Requis = $null
      if ($origine -eq 'installer' -and $M.DemandeInstallation) {
        $d = $M.DemandeInstallation; $p = Get-Champ $d 'pack4k'
        $M.DemandeInstallation = @{ disques = [object[]]@(Get-Champ $d 'disques'); raccourci = (Get-Champ $d 'raccourci' $true); pack4k = @{ choisi = $true; archive = $M.Archive; groupes = [object[]]@(Get-Champ $p 'groupes' @()) } }
        return Start-Installation $M
      }
      return Add-Tache $M 'pack4k' @{ archive = $M.Archive; groupes = (Get-GroupesAPrendre $M) }
    }
    'pack4k-retirer' {
      if ($travail) { return }
      $M.Dialogue = New-Dialogue 'Retirer les décors 4K ?' 'Le jeu reprend ses décors d''origine et la place est libérée sur ton disque.' 'Pour les remettre, il faudra télécharger le pack à nouveau.' @((New-Bouton 'Retirer le pack' 'pack4k-retirer-oui' 'danger'), (New-Bouton 'Garder' 'dialogue-fermer' 'principal'))
    }
    'pack4k-retirer-oui' { $M.Dialogue = $null; if (!$travail) { return Add-Tache $M 'pack4k-retirer' } }

    # Cinématiques
    'video' {
      if ($travail) { return }
      $choisies = Get-VideosChoisies $M
      $M.Choix = [object[]]@(Get-VideosRestantes $M | ForEach-Object { $_ } | Where-Object { if ($_ -eq $param) { $choisies -notcontains $_ } else { $choisies -contains $_ } })
    }
    'cine-tout' { if ($travail) { return }; if ((Get-VideosChoisies $M).Count) { $M.Choix = [object[]]@() } else { $M.Choix = $null } }
    'cine-demarrer' {
      if ($travail -or !(Get-Champ (Get-Champ $M.Etat 'videosPossibles') 'ok' $false) -or !(Get-VideosChoisies $M).Count) { return }
      return Add-Tache $M 'cinematiques-preparer'
    }
    'cine-telecharger' {
      $pretes = Get-Pretes $M
      if ($travail -or !$pretes.Disponible -or !$pretes.Choisies.Count) { return }
      return Add-Tache $M 'cinematiques-telecharger' @{ videos = $pretes.Choisies }
    }

    # Outils
    'verifier' { if (!$travail) { $M.Dialogue = $null; return Add-Tache $M 'verifier' @{ reparer = $true } } }
    'ouvrir-sauvegardes' { return New-Effet 'ouvrir-dossier' 'sauvegardes' }
    'ouvrir-journaux' { return New-Effet 'ouvrir-dossier' 'journaux' }
    'journal' { return New-Effet 'ouvrir-journal' $M.Journal }
    'copier-rapport' { return New-Effet 'copier-rapport' }
    'rapport-copie' { $M.Rapport = $true }
    'tickets' { return New-Effet 'ouvrir-adresse' ($script:PageProjet + '/issues') }
    'projet' { return New-Effet 'ouvrir-adresse' $script:PageProjet }
    'completer-4k' { $M.Dialogue = $null; return Invoke-Action $M 'page:pack4k' }
    'relancer' { return New-Effet 'relancer' }
    'reessayer-etat' { $M.Dialogue = $null; if (!(Test-EnCours $M 'etat')) { return Add-Tache $M 'etat' } }
    'avis-fini' { $M.Avis = $null }
  }
}

function Start-Installation($M) {
  $M.Page = 'installation'; $M.ErreurInstallation = $null; $M.NotesInstallation = @(); $M.Dialogue = $null
  return Add-Tache $M 'installer' $M.DemandeInstallation
}

# Un seul enregistrement à la fois : les clics rapides se regroupent dans le suivant.
function Save-Reglages($M) {
  if (Test-EnCours $M 'regler') { $M.ReglerApres = $true; return }
  $M.ReglerApres = $false
  # Une copie : le modèle peut changer avant que la tâche soit écrite.
  return Add-Tache $M 'regler' @{ reglages = (ConvertTo-Reglages $M.Reglages) }
}

# ---- Suivi d'une tâche ----

function Receive-Evenement($M, $T, $E) {
  switch (Get-Champ $E 'type') {
    'etape' { $T.Etape = @{ Id = [string](Get-Champ $E 'id'); Titre = [string](Get-Champ $E 'titre'); N = [int](Get-Champ $E 'n' 0); Sur = [int](Get-Champ $E 'sur' 0) }; $T.Progres = $null; $T.Info = '' }
    'progres' { $T.Progres = @{ Id = [string](Get-Champ $E 'id'); Fait = [double](Get-Champ $E 'fait' 0); Total = [double](Get-Champ $E 'total' 0); Unite = [string](Get-Champ $E 'unite' 'octets'); Debit = [double](Get-Champ $E 'debit' 0); Reste = (Get-Champ $E 'reste') } }
    'info' { $T.Info = [string](Get-Champ $E 'texte') }
    'attention' { $T.Notes = @(@($T.Notes) + [string](Get-Champ $E 'texte') | Where-Object { $_ } | Select-Object -Unique -Last 6) }
    'video' {
      # Montrée tout de suite. L'état est relu en entier à la fin de la tâche.
      $nom = [string](Get-Champ $E 'nom'); $M.Etat.videos = @(@(Get-VideosFaites $M | ForEach-Object { $_ }) + $nom | Select-Object -Unique)
      $p = Get-Champ $M.Etat 'videosPretes'; $prise = @(@(Get-Champ $p 'videos' @()) | Where-Object { $_ -and (Get-Champ $_ 'nom') -eq $nom })
      if ($prise.Count) { $p.octets = [double](Get-Champ $p 'octets' 0) - [double](Get-Champ $prise[0] 'octets' 0); $p.videos = @(@($p.videos) | Where-Object { (Get-Champ $_ 'nom') -ne $nom }) }
    }
    'fichier-requis' { $M.Requis = @{ Action = $T.Action; Texte = [string](Get-Champ $E 'texte'); Url = [string](Get-Champ $E 'url'); Nom = [string](Get-Champ $E 'nom'); Octets = [long](Get-Champ $E 'octets' 0); Ouvert = $false } }
    'jeu' { $T.Jeu = [int](Get-Champ $E 'pid' 0); $T.JeuDepuis = [DateTime]::UtcNow }
    { $_ -in 'fin', 'erreur', 'annule' } { $T.Fin = $E }
  }
}

# Le moteur contrôle ses fichiers avant d'ouvrir sa fenêtre : la nôtre reste là en attendant, mais pas pour toujours.
function Test-FenetreJeu($T) {
  if (([DateTime]::UtcNow - $T.JeuDepuis).TotalSeconds -gt 45) { return $true }
  try { $p = [Diagnostics.Process]::GetProcessById($T.Jeu) } catch { return $false }
  try { return $p.MainWindowHandle -ne [IntPtr]::Zero } catch { return $false } finally { $p.Dispose() }
}

# Une tâche réussie : un message court, ou une boîte quand il y a quelque chose à lire. Rend vrai dans ce deuxième cas.
function Set-Reussite($M, $T, [string]$Titre, [object[]]$Lignes = @(), [bool]$Relancer = $false) {
  # Drive a refusé le pack pendant que le reste réussissait.
  $manque = [bool]$M.Requis; $M.Requis = $null
  $notes = @($T.Notes | Where-Object { !$manque -or $_ -notmatch '^Le pack 4K n' })
  $liste = @(@($Lignes) + $notes | Where-Object { $_ })
  if (!$manque -and !$liste.Count) { $M.Avis = $Titre; return $false }
  $texte = ''; if ($manque) { $texte = 'Tout le reste a réussi. Il manque une partie des décors 4K : Google Drive refuse le téléchargement automatique pour le moment.' }
  if ($Relancer) {
    $M.Dialogue = New-Dialogue $Titre $texte $(if ($manque) { 'Le launcher va se rouvrir. Va ensuite sur la page Décors 4K pour les compléter.' } else { 'Le launcher va se rouvrir.' }) @(New-Bouton 'Continuer' 'relancer' 'principal') $liste 'relancer'
  } elseif ($manque) { $M.Dialogue = New-Dialogue $Titre $texte '' @((New-Bouton 'Plus tard' 'dialogue-fermer'), (New-Bouton 'Compléter les décors 4K' 'completer-4k' 'principal')) $liste }
  else { $M.Dialogue = New-Dialogue $Titre '' '' @(New-Bouton 'D''accord' 'dialogue-fermer' 'principal') $liste }
  return $true
}

# Le processus est fini et son suivi est lu jusqu'au bout. Rend les effets à exécuter.
function Complete-Tache($M, $T) {
  $M.Taches.Remove($T)
  $fin = $T.Fin; $type = Get-Champ $fin 'type' ''; $resultat = Get-Champ $fin 'resultat'
  if ($type -eq 'fin' -and !(Get-Champ $fin 'ok' $true)) { $type = 'erreur' }
  $code = [string](Get-Champ $fin 'code' ''); $texte = [string](Get-Champ $fin 'texte' ''); $aide = [string](Get-Champ $fin 'aide' '')
  if ($type -notin 'fin', 'annule') {
    $type = 'erreur'
    if (!$texte) { $code = 'arret'; $texte = 'L''opération s''est arrêtée sans prévenir.'; $aide = 'Recommence. Si ça se répète, ouvre le journal.' }
  }
  # Le noyau donne le chemin du journal dans l'aide : le bouton l'ouvre, inutile de l'afficher.
  if ($aide -match '(?m)^\s*Journal : (.+?)\s*$') { $M.Journal = $Matches[1]; $aide = ($aide -replace '(?m)^\s*Journal : .+$', '').Trim() }
  if ($M.FermerApres -and !(Get-Travail $M)) { return New-Effet 'fermer' }

  $echec = { param($titre) $M.Dialogue = New-Dialogue $titre $texte $aide @((New-Bouton 'Ouvrir le journal' 'journal'), (New-Bouton 'Fermer' 'dialogue-fermer' 'principal')) }
  switch ($T.Action) {
    'etat' {
      if ($T.Relecture) { if ($type -eq 'fin') { Set-Etat $M $resultat; return Add-Reprise $M }; return }
      if ($type -ne 'fin') {
        $M.Dialogue = New-Dialogue 'Le launcher ne peut pas lire l''installation' $texte $aide @((New-Bouton 'Ouvrir le journal' 'journal'), (New-Bouton 'Réessayer' 'reessayer-etat' 'principal'))
        return
      }
      Set-Etat $M $resultat; Set-PageDepart $M
      $notes = @(@(Get-Champ $resultat 'avertissements' @()) | Where-Object { $_ })
      if ($notes.Count) { $M.Dialogue = New-Dialogue 'À savoir' $(if ($notes.Count -eq 1) { $notes[0] } else { '' }) '' @(New-Bouton 'D''accord' 'dialogue-fermer' 'principal') $(if ($notes.Count -gt 1) { $notes } else { @() }) }
      if ((Test-Installe $M) -and $M.Reglages.chercherMaj -and !(Test-EnCours $M 'chercher-maj')) { return Add-Tache $M 'chercher-maj' }
      return Add-Reprise $M
    }
    'chercher-reprise' {
      if ($type -eq 'fin' -and (Get-Champ $resultat 'ok' $false)) { $M.Reprise = $M.DerniereDemande }
      $M.DerniereDemande = $null
      return
    }
    'chercher-disques' { if ($type -eq 'fin') { $M.Disques = $resultat } else { $M.DisquesErreur = @($texte, $aide | Where-Object { $_ }) -join ' ' }; return }
    'chercher-maj' {
      if ($type -eq 'fin') {
        $M.Composants = [object[]]@(@(Get-Champ $resultat 'composants' @()) | Where-Object { $_ }); $M.ErreurMaj = $null; $M.NoteMaj = $T.Notes -join ' '
        # Hors ligne, le noyau rend une liste vide et le dit dans une ligne « attention » : ce n'est pas « tout est à jour ».
        if (!$M.Composants.Count) { $M.Composants = $null; $M.ErreurMaj = if ($M.NoteMaj) { $M.NoteMaj } else { 'La recherche n''a rien donné. Réessaie plus tard.' } }
      } else { $M.ErreurMaj = $texte }
      return
    }
    'regler' {
      if ($type -ne 'fin') {
        $M.JouerApres = $false; $M.ReglerApres = $false; $M.Reglages = ConvertTo-Reglages (Get-Champ $M.Etat 'reglages')
        & $echec 'Ce réglage n''a pas été enregistré'; return
      }
      $recus = Get-Champ $resultat 'reglages' $resultat
      if ($M.Etat -and $null -ne $recus) { $M.Etat | Add-Member -NotePropertyName reglages -NotePropertyValue $recus -Force }
      if ($M.ReglerApres) { return Save-Reglages $M }
      $M.Reglages = ConvertTo-Reglages $recus
      if ($M.JouerApres) { $M.JouerApres = $false; return Add-Tache $M 'jouer' @{ mode = $M.Reglages.mode } }
      return
    }
    'jouer' {
      $sortie = [long](Get-Champ $resultat 'code' 0)
      if ($type -eq 'erreur' -and $code -ne 'jeu') {
        & $echec 'Le jeu n''a pas démarré'
        if ($code -in 'jeu-refuse', 'corrections', 'java') { $M.Dialogue.Boutons = @((New-Bouton 'Ouvrir le journal' 'journal'), (New-Bouton 'Fermer' 'dialogue-fermer'), (New-Bouton 'Vérifier et réparer' 'verifier' 'principal')) }
      } elseif ($type -eq 'erreur' -or $sortie -ne 0) { $texte = 'Tes parties enregistrées ne sont pas touchées.'; $aide = 'Relance le jeu. Si ça recommence, le journal dit ce qui s''est passé.'; & $echec 'Le jeu s''est arrêté tout seul' }
      return @((New-Effet 'restaurer'), (Add-Relecture $M))
    }
    'installer' {
      $M.NotesInstallation = $T.Notes
      if ($type -eq 'fin') {
        Set-Etat $M $resultat; Set-PageDepart $M; $M.Archive = $null
        # Garde de quoi relancer l'installation d'un clic si des fichiers disparaissent un jour.
        $M.Reprise = $M.DemandeInstallation; $M.Disques = $null
        [void](Set-Reussite $M $T 'Le jeu est installé. Bon voyage !')
        return Add-Tache $M 'chercher-maj'
      }
      if ($code -eq 'fichier-requis' -and $M.Requis) { $M.ErreurInstallation = @{ Annule = $false; Texte = 'Il manque le fichier des décors 4K.'; Aide = 'Choisis-le à la main, ou change tes choix pour installer sans eux.' }; Set-DialogueRequis $M; return }
      $M.ErreurInstallation = @{ Annule = ($type -eq 'annule'); Texte = $texte; Aide = $aide; Tache = $T }
      return
    }
    'verifier' {
      if ($type -eq 'erreur') { & $echec 'Le contrôle n''est pas allé au bout'; return }
      if ($type -eq 'annule') { return }
      $repares = @(@(Get-Champ $resultat 'repares' @()) | Where-Object { $_ }); $problemes = @(@(Get-Champ $resultat 'problemes' @()) | Where-Object { $_ })
      $titre = if ($repares.Count) { Format-Compte $repares.Count 'réparation faite' 'réparations faites' } elseif ($problemes.Count) { Format-Compte $problemes.Count 'problème trouvé' 'problèmes trouvés' } else { 'Tout est en ordre, rien à réparer.' }
      if ($M.Requis -and !$repares.Count) { $titre = 'Le contrôle est fini' }
      [void](Set-Reussite $M $T $titre @($problemes + @($repares | ForEach-Object { @{ Puce = [string][char]0x2713; Texte = $_ } })))
      return Add-Relecture $M
    }
    'cinematiques-preparer' {
      if ($type -eq 'erreur') { & $echec 'Les outils vidéo ne sont pas prêts'; return }
      if ($type -eq 'annule') { return }
      return Add-Tache $M 'cinematiques' @{ videos = [object[]](Get-VideosChoisies $M) }
    }
    'cinematiques' {
      if ($type -eq 'erreur') { & $echec 'L''amélioration des vidéos s''est arrêtée' }
      elseif ($type -eq 'annule') { $M.Avis = 'En pause. Ça reprendra où ça en était.' }
      else {
        $M.Choix = $null; $faites = @(@(Get-Champ $resultat 'faites' @()) | Where-Object { $_ }).Count; $echecs = @(@(Get-Champ $resultat 'echecs' @()) | Where-Object { $_ })
        if ($echecs.Count) {
          $M.Dialogue = New-Dialogue (Format-Compte $echecs.Count 'vidéo n''a pas pu être améliorée' 'vidéos n''ont pas pu être améliorées') 'Le jeu montre la version d''origine à la place.' '' @((New-Bouton 'Ouvrir le journal' 'journal'), (New-Bouton 'Fermer' 'dialogue-fermer' 'principal')) @($echecs | ForEach-Object { "$(Get-Champ $_ 'nom') : $(Get-Champ $_ 'texte')" })
        } else { $M.Avis = (Format-Compte $faites 'vidéo améliorée' 'vidéos améliorées') + '. À voir dans le jeu.' }
      }
      return Add-Relecture $M
    }
    'cinematiques-telecharger' {
      if ($type -eq 'erreur') { & $echec 'Le téléchargement des cinématiques s''est arrêté' }
      elseif ($type -eq 'annule') { $M.Avis = 'En pause. Ça reprendra où ça en était.' }
      else {
        $M.Choix = $null; $faites = @(@(Get-Champ $resultat 'faites' @()) | Where-Object { $_ }).Count; $echecs = @(@(Get-Champ $resultat 'echecs' @()) | Where-Object { $_ })
        if ($echecs.Count) {
          # Une même raison touche souvent plusieurs vidéos : elle est dite une fois.
          $raisons = [ordered]@{}; foreach ($x in $echecs) { $r = [string](Get-Champ $x 'texte'); $raisons[$r] = @(@($raisons[$r]) + [string](Get-Champ $x 'nom') | Where-Object { $_ }) }
          $M.Dialogue = New-Dialogue (Format-Compte $echecs.Count 'vidéo n''a pas pu être ajoutée' 'vidéos n''ont pas pu être ajoutées') 'Le jeu montre la version d''origine à la place.' '' @(New-Bouton 'Fermer' 'dialogue-fermer' 'principal') @($raisons.Keys | ForEach-Object { "$(Format-Cinematiques $raisons[$_]) : $_" })
        } else { $M.Avis = (Format-Compte $faites 'cinématique HD prête' 'cinématiques HD prêtes') + '. À voir dans le jeu.' }
      }
      return Add-Relecture $M
    }
  }

  # Les actions qui rendent le nouvel état : mettre-a-jour, revenir, pack4k, pack4k-retirer.
  if ($type -eq 'fin') {
    Set-Etat $M $resultat
    if ($T.Action -like 'pack4k*') { $M.Archive = $null }
    $relancer = [bool](Get-Champ $resultat 'relancer' $false)
    # Après un retour, le noyau dit où retrouver une copie des parties : à lire avant que la fenêtre se rouvre.
    $lignes = @(if ($T.Action -eq 'revenir') { $T.Info })
    $titre = switch ($T.Action) { 'mettre-a-jour' { 'La mise à jour est installée.' } 'revenir' { 'La version précédente est de retour.' } 'pack4k' { 'Les décors 4K sont prêts.' } 'pack4k-retirer' { 'Le pack 4K est retiré.' } }
    if ($T.Action -notin 'mettre-a-jour', 'verifier') { $M.Requis = $null }
    $lire = Set-Reussite $M $T $titre $lignes $relancer
    if ($relancer) { if ($lire) { return }; return New-Effet 'relancer' }
    if ($T.Action -in 'mettre-a-jour', 'revenir', 'pack4k') { $M.Composants = $null; if (!(Test-EnCours $M 'chercher-maj')) { return Add-Tache $M 'chercher-maj' } }
    return
  }
  if ($type -eq 'annule') { $M.Avis = 'C''est arrêté. Ce qui est déjà téléchargé est gardé.'; return Add-Relecture $M }
  if ($code -eq 'fichier-requis' -and $M.Requis) { Set-DialogueRequis $M; return }
  & $echec 'Ça n''a pas marché'
  return Add-Relecture $M
}

function Set-DialogueRequis($M) {
  $q = $M.Requis
  $site = if ($q.Url -match '^https://(?:[\w-]+\.)*google\.com/') { 'Google Drive' } else { 'Le site' }
  $taille = if ($q.Octets -gt 0) { " ($(Format-Octets $q.Octets))" } else { '' }
  # Le bouton mis en avant suit l'étape où l'on en est.
  $boutons = @((New-Bouton 'Plus tard' 'dialogue-fermer'), (New-Bouton 'Ouvrir la page' 'fichier-ouvrir-page' $(if ($q.Ouvert) { '' } else { 'principal' })), (New-Bouton 'Choisir le fichier' 'fichier-choisir' $(if ($q.Ouvert) { 'principal' } else { '' })))
  $M.Dialogue = New-Dialogue 'Un fichier à télécharger toi-même' "$site refuse le téléchargement automatique pour le moment, le plus souvent parce que trop de joueurs ont pris ce fichier récemment. Réessaie demain, ou prends-le à la main : l'installation reprendra ensuite toute seule." '' $boutons @("Ouvre la page dans ton navigateur.", "Télécharge « $($q.Nom) »$taille. Si la page refuse aussi, il faut attendre, parfois 24 heures. Le jeu marche déjà sans ce fichier.", 'Reviens ici et choisis ce fichier ZIP, sans le décompresser. Il est souvent dans Téléchargements.')
  $M.Dialogue.Numeros = $true
}

# ---- Affichage ----

function Visible($Condition) { if ($Condition) { return 'Visible' }; return 'Collapsed' }

# Un élément de liste pour WPF : valeurs brutes, sans l'enveloppe que PowerShell pose parfois et que les liaisons ne savent pas convertir.
# Un lecteur d'écran change une case ou un onglet sans « Click ». Vrai si l'état ne vient ni de la page affichée, ni de la dernière vue, ni des données de la ligne.
function Test-Bascule($M, $Vus, [string]$Genre, [string]$Nom, [string]$Action, [bool]$Coche, $Ligne) {
  if (!$Action) { return $false }
  if ($Genre -eq 'RadioButton') { return ($Coche -and $Action -cne "page:$($M.Page)") }
  $affiche = if ($Nom) { Get-Champ $Vus "$Nom.IsChecked" } else { Get-Champ $Ligne 'Coche' }
  return ($null -ne $affiche -and [bool]$affiche -ne $Coche)
}

function New-Element([System.Collections.IDictionary]$Champs) {
  $o = [ordered]@{}
  foreach ($c in $Champs.Keys) {
    $v = $Champs[$c]
    if ($v -is [bool]) { $o[$c] = [bool]$v } elseif ($v -is [double]) { $o[$c] = [double]$v } elseif ($v -is [array]) { $o[$c] = [object[]]$v }
    elseif ($c -like 'Action*' -or $c -like 'Voir*' -or $c -eq 'Chemin') { $o[$c] = [string]$v } else { $o[$c] = [string](Format-Typo $v) }
  }
  return [pscustomobject]$o
}
function New-Lignes($Textes) { return , [object[]]@(@($Textes) | Where-Object { $_ } | ForEach-Object { New-Element @{ Texte = [string]$_ } }) }

# Avancement d'une tâche en mots et en pourcentage. Pourcent vaut -1 quand on ne sait pas.
function Get-Avancement($T) {
  $a = @{ Titre = ''; Compte = ''; Pourcent = [double]-1; Detail = ''; Reste = '' }
  if (!$T) { return $a }
  if ($T.Etape) { $a.Titre = $T.Etape.Titre; if ($T.Etape.Sur -gt 1) { $a.Compte = "$(if ($T.Action -in 'cinematiques', 'cinematiques-telecharger') { 'Vidéo' } else { 'Partie' }) $($T.Etape.N) sur $($T.Etape.Sur)" } }
  $p = $T.Progres
  # À zéro, une partie longue n'a pas commencé à compter : la barre vivante vaut mieux qu'un 0 % figé.
  if ($p -and $p.Total -gt 0 -and $p.Fait -gt 0) {
    $a.Pourcent = [Math]::Max(0, [Math]::Min(100, [Math]::Floor($p.Fait * 100 / $p.Total)))
    if ($p.Unite -eq 'octets') {
      $a.Detail = "$(Format-Octets $p.Fait) sur $(Format-Octets $p.Total)"
      if ($p.Debit -gt 0 -and $p.Fait -lt $p.Total) { $a.Detail += " · $(Format-Debit $p.Debit)" }
    } else { $a.Detail = "$(Format-Entier $p.Fait) sur $(Format-Entier $p.Total)$(if ($T.Action -eq 'cinematiques') { ' images' } elseif ($T.Action -eq 'installer') { ' fichiers' })" }
    if ($null -ne $p.Reste -and $p.Fait -lt $p.Total) { $a.Reste = Format-Duree $p.Reste }
  }
  return $a
}

# Une ligne par élément à l'écran. Le moteur et les modèles HD sont testés ensemble : ils n'en font qu'une.
function Get-LignesMaj($M) {
  $groupes = @(@{ Id = 'jeu'; Nom = 'Jeu en français et modèles HD'; Ids = 'moteur', 'hd' }, @{ Id = 'pack4k'; Nom = 'Décors 4K'; Ids = , 'pack4k' }, @{ Id = 'java'; Nom = 'Java'; Ids = , 'java' }, @{ Id = 'severed'; Nom = 'Severed Chains'; Ids = , 'severed' })
  $libre = !(Get-Travail $M)
  return , [object[]]@(foreach ($g in $groupes) {
    $c = @(@($M.Composants) | Where-Object { $g.Ids -contains (Get-Champ $_ 'id') })
    # Un pack jamais installé se propose sur sa page, pas ici.
    if (!$c.Count -or ($g.Id -eq 'pack4k' -and !(Get-Pack4K $M).Present)) { continue }
    $dispo = @($c | Where-Object { (Get-Champ $_ 'etat') -eq 'disponible' }); $nouveau = @($c | Where-Object { (Get-Champ $_ 'etat') -eq 'non-testee' })
    $etat = if ($dispo.Count) { 'disponible' } elseif ($nouveau.Count) { 'non-testee' } else { 'a-jour' }
    $montres = @(if ($dispo.Count) { $dispo } elseif ($nouveau.Count) { $nouveau } else { $c })
    $versions = @(foreach ($x in $montres) {
      $i = [string](Get-Champ $x 'installee'); $d = [string](Get-Champ $x 'disponible')
      $v = if ($etat -eq 'a-jour' -or !$d -or $d -eq $i) { "version $i" } elseif ($d -like 'version *') { "$i vers la $d" } elseif ($i) { "$i vers $d" } else { "version $d" }
      if ($montres.Count -gt 1) { "$(if ((Get-Champ $x 'id') -eq 'hd') { 'modèles HD' } else { 'LOD-FR' }) $v" } else { $v }
    }) -join ' · '
    # Pour le pack, la taille connue est celle du ZIP entier, alors que seuls les fichiers changés sont pris.
    $octets = [double]0; foreach ($x in $dispo | Where-Object { (Get-Champ $_ 'id') -ne 'pack4k' }) { $octets += [double](Get-Champ $x 'octets' 0) }
    $nouveautes = if ($etat -eq 'a-jour') { @() } elseif ($etat -eq 'non-testee') { 'Cette version sera proposée ici quand elle aura été essayée avec le jeu en français.' } else { @($montres | ForEach-Object { @(Get-Champ $_ 'nouveautes' @()) } | Where-Object { $_ } | Select-Object -Unique -First 6) }
    $page = @($montres | Where-Object { [string](Get-Champ $_ 'page') -match '^https://' })
    New-Element ([ordered]@{
      Nom = $g.Nom; Versions = $versions.Substring(0, 1).ToUpperInvariant() + $versions.Substring(1); Nouveautes = (New-Lignes $nouveautes); Etat = $etat
      VoirAJour = (Visible ($etat -eq 'a-jour')); VoirNonTestee = (Visible ($etat -eq 'non-testee')); VoirBouton = (Visible ($etat -eq 'disponible')); VoirPage = (Visible ($page.Count -and $etat -ne 'a-jour'))
      Actif = [bool]$libre; Action = 'maj:' + (@($dispo | ForEach-Object { Get-Champ $_ 'id' }) -join ','); ActionPage = 'page-composant:' + $(if ($page.Count) { Get-Champ $page[0] 'id' } else { '' })
      Bouton = 'Mettre à jour' + $(if ($octets -gt 0) { " ($(Format-Octets $octets))" }); NomBouton = "Mettre à jour $($g.Nom)"; NomPage = "Voir la page de $($g.Nom)"
    })
  })
}

function Get-LignesGroupes($M, [bool]$Actif) {
  $actifs = @($M.Reglages.pack4k.groupes)
  return , [object[]]@($script:Groupes4K | ForEach-Object { New-Element ([ordered]@{ Nom = $_.Nom; Texte = $_.Texte; Coche = ($actifs -contains $_.Id); Actif = $Actif; Action = 'groupe:' + $_.Id }) })
}

function Get-LignesVideos($M, $Travail) {
  $faites = Get-VideosFaites $M; $choisies = Get-VideosChoisies $M; $verbe = $(if ((Get-Pretes $M).Disponible) { 'Choisir' } else { 'Améliorer' }); $n = 0
  $encours = if ($Travail -and $Travail.Action -in 'cinematiques', 'cinematiques-telecharger' -and $Travail.Etape) { $Travail.Etape.Titre } else { '' }
  return , [object[]]@(foreach ($d in $script:Videos) {
    foreach ($v in $d.Noms) {
      $n++; $faite = $faites -contains $v; $actuelle = !$faite -and $encours -eq "Cinématique $n, CD $($d.Disque)"
      $texte = if ($faite) { 'Améliorée' } elseif ($actuelle) { 'En cours' } elseif ($Travail -and $Travail.Action -like 'cinematiques*' -and $choisies -contains $v) { 'En attente' } else { 'D''origine' }
      New-Element ([ordered]@{ Nom = "Cinématique $n, CD $($d.Disque)"; Texte = "$texte · $v"; NomComplet = "$verbe la cinématique $n du CD $($d.Disque)"; Coche = ($choisies -contains $v); Action = "video:$v"; VoirCase = (Visible (!$faite -and !$Travail)); VoirTexte = (Visible ($faite -or $Travail)); VoirFaite = (Visible $faite); VoirEnCours = (Visible $actuelle) })
    }
  })
}

function Get-Vue($M) {
  $v = [ordered]@{}
  $travail = Get-Travail $M; $installe = Test-Installe $M; $pack = Get-Pack4K $M; $libre = [bool](!$travail -and !$M.FermerApres); $r = $M.Reglages
  $assistant = $M.Page -in 'disques', 'options', 'installation', 'chargement'

  foreach ($p in @{ PageChargement = 'chargement'; PageDisques = 'disques'; PageOptions = 'options'; PageInstallation = 'installation'; PageAccueil = 'accueil'; PageMaj = 'maj'; Page4K = 'pack4k'; PageCine = 'cine'; PageOutils = 'outils' }.GetEnumerator()) { $v["$($p.Key).Visibility"] = Visible ($M.Page -eq $p.Value) }
  $v['Menu.Visibility'] = Visible (!$assistant)
  $version = if ($M.Version) { $M.Version } else { [string](Get-Champ (Get-Champ $M.Etat 'versions') 'moteur' '') }
  $v['TitreVersion.Text'] = 'Legend of Dragoon FR' + $(if ($version) { " · version $version" } else { '' })
  $v['VoileAccueil.Visibility'] = Visible ($M.Page -in 'accueil', 'chargement'); $v['VoilePage.Visibility'] = Visible ($M.Page -notin 'accueil', 'chargement')
  foreach ($o in @{ OngletAccueil = 'accueil'; OngletMaj = 'maj'; Onglet4K = 'pack4k'; OngletCine = 'cine'; OngletOutils = 'outils' }.GetEnumerator()) { $v["$($o.Key).IsChecked"] = [bool]($M.Page -eq $o.Value) }

  # Disques
  $cherche = Test-EnCours $M 'chercher-disques'
  $trouves = @(@(Get-Champ $M.Disques 'disques' @()) | Where-Object { $_ } | ForEach-Object { [int](Get-Champ $_ 'numero' 0) })
  $copies = @(@(Get-Champ $M.Disques 'disques' @()) | Where-Object { $_ -and (Get-Champ $_ 'copie' $false) } | ForEach-Object { [int](Get-Champ $_ 'numero' 0) })
  foreach ($n in 1..4) {
    $ok = $trouves -contains $n
    $v["Disque$n.Tag"] = $(if ($ok) { 'allume' } else { '' })
    $v["DisqueTexte$n.Text"] = $(if ($copies -contains $n) { 'Reconnu, sera copié' } elseif ($ok) { 'Reconnu' } elseif ($cherche) { 'Recherche…' } elseif ($M.Disques) { $(if (@(@(Get-Champ $M.Disques 'problemes' @()) | Where-Object { [string](Get-Champ $_ 'texte') -match "\bdisque $n\b" }).Count) { 'Refusé' } else { 'Manquant' }) } else { 'En attente' })
  }
  $nb = @($trouves | Where-Object { $_ -in 1..4 } | Select-Object -Unique).Count
  $v['DisquesResume.Text'] = $(if ($cherche) { $info = @($M.Taches | Where-Object { $_.Action -eq 'chercher-disques' })[0].Info; if ($info) { $info } else { 'Lecture des disques, quelques secondes…' } } elseif ($M.DisquesErreur) { $M.DisquesErreur } elseif (!$M.Disques) { $(if ($M.Reprise) { 'Tu peux aussi choisir un autre dossier.' } else { 'Choisis un dossier pour commencer.' }) } elseif ($nb -eq 4) { 'Tout est bon, tu peux continuer.' } elseif ($nb) { "$(Format-Compte $nb 'disque reconnu' 'disques reconnus') sur 4." } else { 'Aucun disque français reconnu dans ce dossier.' })
  $v['DisquesCopie.Visibility'] = Visible $copies.Count
  $v['DisquesCopie.Text'] = $(if ($copies.Count -gt 1) { 'Ces disques sont dans OneDrive ou derrière un lien. Ils seront copiés pendant l''installation, puis la copie sera effacée. C''est normal.' } else { 'Ce disque est dans OneDrive ou derrière un lien. Il sera copié pendant l''installation, puis la copie sera effacée. C''est normal.' })
  $v['DisquesTitre.Text'] = $(if ($nb -eq 4) { 'Tes 4 disques sont là' } else { 'Où sont tes 4 disques ?' })
  $v['DisquesConsigne.Text'] = 'Le jeu a besoin de tes propres disques français, copiés sur ce PC en fichiers .bin ou .img. Choisis le dossier qui les contient, ou glisse-le dans cette fenêtre.'; $v['DisquesConsigne.Visibility'] = Visible ($nb -ne 4)
  $v['DisquesDossier.Text'] = Format-Chemin ([string]$M.Dossier); $v['DisquesDossier.Visibility'] = Visible $M.Dossier
  $problemes = [object[]]@(@(Get-Champ $M.Disques 'problemes' @()) | Where-Object { $_ } | ForEach-Object { New-Element ([ordered]@{ Chemin = [string](Get-Champ $_ 'chemin' '') -replace '^.*[\\/]', ''; Texte = [string](Get-Champ $_ 'texte' '') }) })
  # Des disques plus petits laissent la place aux explications.
  foreach ($n in 1..4) { foreach ($c in 'Width', 'Height') { $v["Disque$n.$c"] = [double]$(if ($problemes.Count) { 92 } else { 128 }) } }
  $v['ProblemesTitre.Text'] = $(if ($nb -eq 4) { 'À savoir' } else { 'Ce qui bloque' })
  $v['CarteProblemes.Visibility'] = Visible $problemes.Count; $v['ListeProblemes.ItemsSource'] = $problemes
  $v['BandeauReprise.Visibility'] = Visible ($M.Reprise -and !$M.Disques)
  $v['BoutonDossier.Content'] = $(if ($M.Dossier) { 'Choisir un autre dossier' } else { 'Choisir le dossier' })
  $v['BoutonDossier.Visibility'] = Visible ($nb -ne 4); $v['BoutonAutreDossier.Visibility'] = Visible ($nb -eq 4)
  $v['BoutonDossier.IsEnabled'] = [bool](!$cherche); $v['BoutonAutreDossier.IsEnabled'] = [bool](!$cherche)
  $v['BoutonVersOptions.IsEnabled'] = [bool]($nb -eq 4 -and !$cherche)

  # Options
  $besoin = Get-PlaceDemandee $M
  $v['Option4K.IsChecked'] = [bool]$M.Option4K; $v['OptionRaccourci.IsChecked'] = [bool]$M.Raccourci
  $v['Option4KTexte.Text'] = "Lieux, arènes et carte du monde repeints par qmqz. Facultatif : $(Format-Octets $script:Place4K) à télécharger et à garder sur ton disque."
  $manque = ($null -ne $M.PlaceLibre -and $M.PlaceLibre -lt $besoin)
  $v['PlaceTexte.Text'] = "Place nécessaire : $(Format-Besoin $besoin)" + $(if ($null -ne $M.PlaceLibre) { ". Disponible sur ce disque : $(Format-Octets $M.PlaceLibre)." } else { '.' })
  $v['PlaceBarre.Value'] = [double]$(if (!$M.PlaceLibre) { 0 } elseif ($manque) { [Math]::Floor($M.PlaceLibre * 100 / $besoin) } else { [Math]::Ceiling($besoin * 100 / $M.PlaceLibre) })
  $v['PlaceBarre.Tag'] = $(if ($manque) { 'manque' } else { '' }); $v['PlaceBarre.Visibility'] = Visible ($null -ne $M.PlaceLibre); $v['PlaceManque.Visibility'] = Visible $manque
  $v['PlaceAlerte.Text'] = $(if ($manque) { "Il manque $(Format-Octets ($besoin - $M.PlaceLibre)). " + $(if ($M.Option4K -and $M.PlaceLibre -ge (Get-PlaceBaseDemandee $M)) { "Sans les décors 4K, $(Format-Besoin (Get-PlaceBaseDemandee $M)) suffisent. Tu peux aussi libérer de la place." } else { 'Libère de la place, puis reviens dans cette fenêtre.' }) } else { '' })
  $v['BoutonInstaller.IsEnabled'] = [bool](!$manque -and $libre)

  # Installation
  $inst = if ($travail -and $travail.Action -eq 'installer') { $travail } else { $null }
  # Arrêtée, elle montre encore où elle en était.
  $err = $M.ErreurInstallation; $arrete = [bool](!$inst); $vue = $(if ($inst) { $inst } elseif ($err) { $err['Tache'] }); $a = Get-Avancement $vue
  if ($arrete) { $a.Reste = ''; $a.Detail = ($a.Detail -split ' · ')[0] }
  $v['InstallationTitre.Text'] = $(if ($inst -and $inst.Annulation) { 'On s''arrête…' } elseif ($inst) { 'Ton jeu s''installe' } elseif ($err -and $err.Annule) { 'Installation en pause' } else { 'L''installation s''est arrêtée' })
  $v['InstallationSous.Text'] = $(if ($inst) { 'Tu peux continuer à utiliser ton PC. Si tu arrêtes, ce qui est téléchargé est gardé.' } else { 'Ce qui est déjà téléchargé est gardé. Tu peux reprendre où ça en était.' })
  $v['InstallationCompte.Text'] = $a.Compte
  $v['InstallationEtape.Text'] = $(if ($a.Titre) { $a.Titre } elseif ($inst) { 'Préparation' } elseif ($err -and $err.Annule) { 'En pause' } else { 'Arrêtée' })
  $v['InstallationPourcent.Text'] = $(if ($a.Pourcent -ge 0) { "$([int]$a.Pourcent) %" } else { '' })
  $v['InstallationBarre.Value'] = [double][Math]::Max(0, $a.Pourcent); $v['InstallationBarre.Tag'] = $(if ($inst -and $a.Pourcent -lt 0) { 'inconnu' } else { '' })
  $v['InstallationDetail.Text'] = $a.Detail; $v['InstallationReste.Text'] = $(if ($a.Reste) { "Encore $($a.Reste)" + $(if ($a.Compte) { ' pour cette partie' }) } else { '' })
  $pas = @(); if ($vue -and $vue.Etape -and $vue.Etape.Sur -gt 1) { $pas = @(foreach ($n in 1..$vue.Etape.Sur) { New-Element @{ Plein = [double]$(if ($n -lt $vue.Etape.N) { 1 } elseif ($n -eq $vue.Etape.N) { 0.55 } else { 0 }) } }) }
  $v['InstallationPas.ItemsSource'] = [object[]]$pas
  $v['InstallationErreur.Visibility'] = Visible ($arrete -and $err -and !$err.Annule); $v['InstallationErreurTexte.Text'] = $(if ($err) { $err.Texte } else { '' }); $v['InstallationErreurAide.Text'] = $(if ($err) { $err.Aide } else { '' })
  $v['InstallationInfo.Text'] = $(if ($inst) { $inst.Info } else { '' }); $v['InstallationInfo.Visibility'] = Visible ($inst -and $inst.Info)
  $v['InstallationNotes.ItemsSource'] = New-Lignes $(if ($inst) { $inst.Notes } else { $M.NotesInstallation })
  $v['BoutonAnnulerInstallation.Visibility'] = Visible $inst; $v['BoutonAnnulerInstallation.IsEnabled'] = [bool]($inst -and !$inst.Annulation)
  foreach ($b in 'BoutonReprendre', 'BoutonRetourOptions') { $v["$b.Visibility"] = Visible $arrete }
  $v['BoutonJournalInstallation.Visibility'] = Visible ($arrete -and $err -and !$err.Annule)

  # Accueil
  $jeu = ($travail -and $travail.Action -eq 'jouer')
  $v['BoutonJouer.IsEnabled'] = [bool]($libre -and $installe -and !$M.JouerApres)
  $v['JouerTexte.Text'] = $(if ($jeu -and $travail.Reduit) { 'En jeu' } elseif ($jeu -and $travail.JeuDepuis) { 'Ouverture…' } elseif ($jeu -or $M.JouerApres) { 'Lancement…' } else { 'Jouer' })
  $v['EtatTexte.Text'] = $(if ($jeu -and $travail.Reduit) { 'Bonne partie. Le launcher reviendra quand tu fermeras le jeu.' } elseif ($jeu -and $travail.JeuDepuis) { 'Le jeu contrôle ses fichiers. Sa fenêtre s''ouvre dans quelques secondes.' } elseif ($jeu) { if ($travail.Info) { $travail.Info } else { 'On prépare le jeu.' } } elseif ($travail -and $travail.Action -like 'cinematiques*') { 'Mets les vidéos en pause pour jouer.' } elseif ($travail) { 'Tu pourras jouer quand l''opération en bas sera finie.' } else { 'Prêt à jouer' })
  $v['EtatPoint.Visibility'] = Visible $libre
  $v['ReglageModeles.IsChecked'] = [bool]($r.mode -eq 'hd'); $v['ReglageFormes.IsChecked'] = [bool]($r.mode -eq 'hd' -and $r.formesRondes); $v['ReglageEffets.IsChecked'] = [bool]$r.effetsHD
  $v['Reglage4K.IsChecked'] = [bool]($pack.Present -and $r.pack4k.actif)
  $actifs = @($r.pack4k.groupes).Count; $sur = $script:Groupes4K.Count
  $v['Reglage4KTexte.Text'] = $(if (!$pack.Present) { 'Pas encore installés.' } elseif ($pack.Nouveaux.Count) { 'De nouveaux décors à ajouter.' } elseif (!$pack.Complet) { 'Il manque des fichiers.' } elseif ($actifs -eq $sur) { 'Tout est en 4K.' } else { "$(Format-Compte $actifs 'groupe' 'groupes') sur $sur." })
  $v['BoutonGroupes.Content'] = $(if (!$pack.Present) { 'Les installer' } elseif ($pack.Nouveaux.Count) { 'Les ajouter' } elseif (!$pack.Complet) { 'Compléter' } else { 'Choisir le détail' }); $v['BoutonGroupes.Tag'] = $(if ($pack.Complet -and $pack.Present) { 'volet' } else { 'page:pack4k' })
  $faites = (Get-VideosFaites $M).Count; $toutes = @($script:Videos | ForEach-Object { $_.Noms }).Count
  $v['ReglageVideos.IsChecked'] = [bool]($faites -and $r.videosHD)
  $pretes = Get-Pretes $M; $offre = [bool]($pretes.Disponible -and $pretes.Restantes)
  $v['ReglageVideosTexte.Text'] = $(if ($faites) { "$(Format-Compte $faites 'vidéo prête' 'vidéos prêtes') sur $toutes." } elseif ($offre) { 'Pas encore téléchargées.' } else { 'Aucune vidéo prête pour l''instant.' })
  $v['BoutonVoirVideos.Content'] = $(if (!$offre) { 'Voir les vidéos' } elseif ($faites) { 'Compléter' } else { 'Les télécharger' })
  foreach ($e in 'ReglageModeles', 'ReglageEffets', 'ReglageChercherMaj') { $v["$e.IsEnabled"] = $libre }
  $v['ReglageFormes.IsEnabled'] = [bool]($libre -and $r.mode -eq 'hd'); $v['Reglage4K.IsEnabled'] = [bool]($libre -and $pack.Present); $v['ReglageVideos.IsEnabled'] = [bool]($libre -and $faites)

  # Mises à jour
  $maj = Get-LignesMaj $M; $dispo = @($maj | Where-Object { $_.Etat -eq 'disponible' }); $chercheMaj = Test-EnCours $M 'chercher-maj'
  $v['ListeMaj.ItemsSource'] = $maj
  $v['MajResume.Text'] = $(if ($chercheMaj) { 'Recherche en cours…' } elseif ($M.ErreurMaj) { $M.ErreurMaj } elseif ($null -eq $M.Composants) { 'Pas encore vérifié.' } elseif ($dispo.Count) { (Format-Compte $dispo.Count 'mise à jour disponible' 'mises à jour disponibles') + '.' } elseif (@($maj | Where-Object { $_.Etat -eq 'non-testee' }).Count) { 'Rien à installer pour l''instant.' } else { 'Tout est à jour.' })
  if (!$chercheMaj -and !$M.ErreurMaj -and $M.NoteMaj) { $v['MajResume.Text'] += ' ' + $M.NoteMaj }
  $v['BoutonChercherMaj.IsEnabled'] = [bool](!$chercheMaj -and $libre)
  $v['PastilleMaj.Visibility'] = Visible $dispo.Count; $v['BandeauMaj.Visibility'] = Visible ($dispo.Count -and $libre)
  $v['BandeauMajTexte.Text'] = $(if ($dispo.Count) { "Mise à jour disponible : $(@($dispo | ForEach-Object { $_.Nom }) -join ', ')" } else { '' })
  $avant = Get-Champ $M.Etat 'precedent'; $versionAvant = [string](Get-Champ $avant 'moteur' '')
  $v['CartePrecedent.Visibility'] = Visible $avant; $v['BoutonRevenir.IsEnabled'] = $libre
  $v['PrecedentTexte.Text'] = 'Tu peux remettre celle d''avant' + $(if ($versionAvant) { ", la $versionAvant." } else { '.' })
  $v['ReglageChercherMaj.IsChecked'] = [bool]$r.chercherMaj

  # Décors 4K
  $incomplet = $pack.Present -and !$pack.Complet
  $entier = $pack.Present -and $pack.Complet
  $v['Pack4KEtat.Text'] = $(if ($entier) { 'Tes décors 4K sont installés' } elseif ($pack.Nouveaux.Count) { 'De nouvelles parties à ajouter' } elseif ($incomplet) { 'Il manque des fichiers' } else { 'Pas encore installés' })
  $v['Pack4KTexte.Text'] = $(if ($entier) { $x = Get-Champ (Get-Champ $M.Etat 'versions') 'pack4k'; if ($x) { "Pack de qmqz, version $x." } else { 'Pack de qmqz.' } } elseif ($pack.Nouveaux.Count) { "$($pack.Nouveaux -join ', '). Le reste est déjà là et ne sera pas repris." } elseif ($incomplet) { 'Le launcher peut remettre seulement ce qui manque.' } else { "$(Format-Octets $script:Place4K) à télécharger et à garder sur ton disque. Tu peux arrêter et reprendre plus tard." })
  $v['Bouton4KInstaller.Content'] = $(if ($pack.Nouveaux.Count) { 'Ajouter' } elseif ($incomplet) { 'Compléter' } else { 'Installer les décors 4K' }); $v['Actions4K.Visibility'] = Visible (!$entier); $v['Bouton4KRetirer.Visibility'] = Visible $pack.Present
  foreach ($b in 'Installer', 'Fichier', 'Retirer') { $v["Bouton4K$b.IsEnabled"] = $libre }
  $v['Carte4KGroupes.Visibility'] = Visible $pack.Present
  $v['Groupes4KNote.Text'] = $(if ($r.pack4k.actif) { 'Le changement se voit au prochain lancement du jeu.' } else { 'Les décors 4K sont coupés sur l''accueil : ces choix serviront quand tu les rallumeras.' })
  $groupes = Get-LignesGroupes $M $libre
  $v['ListeGroupes.ItemsSource'] = $groupes; $v['VoletGroupes.ItemsSource'] = $groupes; $v['Volet.Visibility'] = Visible $M.Volet

  # Cinématiques
  $possible = Get-Champ $M.Etat 'videosPossibles'; $ok = [bool](Get-Champ $possible 'ok' $false); $cine = ($travail -and $travail.Action -like 'cinematiques*'); $choisies = (Get-VideosChoisies $M).Count; $restantes = (Get-VideosRestantes $M).Count
  $v['CineOui.Visibility'] = Visible $ok; $v['CineNon.Visibility'] = Visible (!$ok)
  # Le pack d'abord : il va à tout le monde. La carte graphique n'est alors qu'un second choix, et son absence n'est plus un refus.
  $v['CineIntro.Text'] = $(if ($pretes.Disponible) { 'Les vidéos du jeu, redessinées en haute définition. Le son reste celui de tes disques.' } else { 'Ta carte graphique redessine les vidéos du jeu, image par image. Les vidéos restent sur ton PC.' })
  $v['CineEssai.Visibility'] = Visible (!$pretes.Disponible); $v['CartePretes.Visibility'] = Visible $pretes.Disponible; $v['CarteCine.Visibility'] = Visible (!$pretes.Disponible -or ($ok -and $restantes))
  $v['PretesFilm.Visibility'] = Visible $offre; $v['PretesOui.Visibility'] = Visible (!$offre)
  $v['PretesTitre.Text'] = $(if ($offre) { 'Elles sont déjà faites, il reste à les télécharger' } else { 'Tes cinématiques HD sont prêtes' })
  $v['PretesTexte.Text'] = $(if ($offre) { "$(Format-Octets $pretes.Total) à télécharger. Pas besoin d'une carte graphique spéciale. Elles se débloquent toutes seules grâce à tes CD du jeu. Tu peux arrêter et reprendre plus tard." } elseif ($r.videosHD) { 'Le jeu les montre à la place des originales.' } else { 'Elles sont coupées sur l''accueil. Rallume-les pour les voir dans le jeu.' })
  $v['BoutonPretes.Content'] = $(if (!$pretes.Choisies.Count) { 'Coche au moins une vidéo' } else { $(if ($pretes.Choisies.Count -eq $pretes.Restantes) { 'Télécharger les cinématiques HD' } else { "Télécharger $(Format-Compte $pretes.Choisies.Count 'vidéo' 'vidéos')" }) + $(if ($pretes.Octets -gt 0) { " ($(Format-Octets $pretes.Octets))" }) })
  $v['BoutonPretes.Visibility'] = Visible ($offre -and !$cine); $v['BoutonPretes.IsEnabled'] = [bool]($libre -and $pretes.Choisies.Count)
  $v['BoutonCineSecond.Content'] = 'Les faire avec ma carte graphique'; $v['BoutonCineSecond.Visibility'] = Visible (!$cine -and $pretes.Disponible); $v['BoutonCineSecond.IsEnabled'] = [bool]($libre -and $ok -and $choisies)
  $v['CineCondition.Text'] = $(if ($ok -and $pretes.Disponible) { 'Ta carte graphique peut aussi les faire.' } elseif ($ok) { 'Ta carte graphique convient.' } else { $raison = [string](Get-Champ $possible 'raison' ''); if ($raison) { $raison } else { 'Il faut une carte graphique NVIDIA.' } })
  $v['BoutonCine.Content'] = $(if ($choisies -and $restantes) { "Améliorer $(Format-Compte $choisies 'vidéo' 'vidéos')" } elseif ($restantes) { 'Coche au moins une vidéo' } else { 'Toutes sont faites' })
  $v['BoutonCine.Visibility'] = Visible (!$cine -and !$pretes.Disponible); $v['BoutonCine.IsEnabled'] = [bool]($libre -and $ok -and $choisies)
  $v['CineCompte.Text'] = "$(Format-Compte $faites 'vidéo améliorée' 'vidéos améliorées') sur $toutes"
  $v['BoutonCineTout.Content'] = $(if ($choisies) { 'Tout décocher' } else { 'Tout cocher' }); $v['BoutonCineTout.Visibility'] = Visible ($restantes -and $libre -and ($ok -or $offre))
  $v['ListeVideos.ItemsSource'] = Get-LignesVideos $M $travail

  # Outils
  $noms = [ordered]@{ moteur = 'LOD-FR'; hd = 'modèles HD'; severed = 'Severed Chains'; java = 'Java'; pack4k = 'décors 4K' }
  $v['OutilsVersions.Text'] = (@(foreach ($n in $noms.Keys) { $x = Get-Champ (Get-Champ $M.Etat 'versions') $n; if ($x) { "$($noms[$n]) $x" } }) -join ' · ')
  $v['BoutonVerifier.IsEnabled'] = $libre
  $v['BoutonRapport.Content'] = $(if ($M.Rapport) { 'Rapport copié' } else { 'Copier le rapport' })

  # Bandeau de tâche
  $bandeau = $travail -and !$jeu -and $M.Page -ne 'installation'
  $v['BandeauTache.Visibility'] = Visible $bandeau
  if ($bandeau) {
    $a = Get-Avancement $travail; $nomTache = $script:TitresTaches[$travail.Action]
    $v['TacheTitre.Text'] = $(if ($travail.Annulation) { 'On s''arrête…' } elseif ($a.Titre) { "$nomTache · $($a.Titre)" } else { $nomTache })
    $v['TacheDetail.Text'] = @($(if ($a.Compte) { $a.Compte.ToLowerInvariant() }), $a.Detail, $(if ($a.Reste) { "encore $($a.Reste)$(if ($travail.Action -eq 'cinematiques') { ' en tout' } elseif ($travail.Action -eq 'cinematiques-telecharger') { ' pour cette vidéo' })" }) | Where-Object { $_ }) -join ' · '
    $v['TacheInfo.Text'] = $travail.Info; $v['TacheInfo.Visibility'] = Visible $travail.Info
    $v['TacheBarre.Value'] = [double][Math]::Max(0, $a.Pourcent); $v['TacheBarre.Tag'] = $(if ($a.Pourcent -lt 0) { 'inconnu' } else { '' })
    # La tâche s'arrête au prochain point sûr. Si ça traîne, on peut partir : elle finira de s'arrêter seule.
    $long = $M.FermerApres -and $travail.AnnulationDepuis -and ([DateTime]::UtcNow - $travail.AnnulationDepuis).TotalSeconds -gt 20
    $v['BoutonAnnuler.Content'] = $(if ($long) { 'Fermer sans attendre' } elseif ($cine) { 'Mettre en pause' } else { 'Annuler' }); $v['BoutonAnnuler.Tag'] = $(if ($long) { 'fermer-sans-attendre' } else { 'annuler' })
    $v['BoutonAnnuler.IsEnabled'] = [bool]($long -or !$travail.Annulation)
  }

  $v['Avis.Visibility'] = Visible $M.Avis; $v['AvisTexte.Text'] = [string]$M.Avis
  $d = $M.Dialogue
  $v['Dialogue.Visibility'] = Visible $d
  if ($d) {
    $v['DialogueTitre.Text'] = $d.Titre; $v['DialogueTexte.Text'] = $d.Texte; $v['DialogueTexte.Visibility'] = Visible $d.Texte; $v['DialogueAide.Text'] = $d.Aide; $v['DialogueAide.Visibility'] = Visible $d.Aide
    $n = 0; $v['DialogueListe.ItemsSource'] = [object[]]@(@($d.Liste) | Where-Object { $_ } | ForEach-Object { $n++; $fait = $_ -is [hashtable]; New-Element ([ordered]@{ Puce = $(if ($fait) { $_.Puce } elseif ($d.Numeros) { "$n." } else { '•' }); Texte = [string]$(if ($fait) { $_.Texte } else { $_ }) }) })
    $v['DialogueBoutons.ItemsSource'] = [object[]]@($d.Boutons | ForEach-Object { New-Element ([ordered]@{ Texte = $_.Texte; Action = $_.Action; Genre = $_.Genre }) })
  }
  foreach ($cle in @($v.Keys)) { if ($cle -ne 'DisquesDossier.Text' -and ($cle -like '*.Text' -or $cle -like '*.Content')) { $v[$cle] = [string](Format-Typo ([string]$v[$cle])) } }
  return $v
}

# ---- Rapport pour un ticket ----

# Retire d'un texte le nom de l'utilisateur, celui du PC et tous les chemins. Mieux vaut en retirer trop.
function Hide-Prive([string]$Texte, [string]$Racine, [string[]]$Noms) {
  $t = $Texte
  foreach ($forme in @($Racine, $Racine.Replace('\', '\\'), $Racine.Replace('\', '/'), [Uri]::EscapeUriString($Racine.Replace('\', '/'))) | Select-Object -Unique) {
    if ($forme.Length -gt 3) { $t = [regex]::Replace($t, [regex]::Escape($forme), '<jeu>', 'IgnoreCase') }
  }
  # Un chemin peut contenir des espaces : on coupe au premier caractère interdit dans un nom de fichier.
  $t = [regex]::Replace($t, '(?i)(?<![a-z0-9])[a-z]:(?:\\|/(?!/))[^"<>|*?:\r\n]*', '<chemin>')
  $t = [regex]::Replace($t, '(?<![\\:])\\\\[^\s\\"<>|*?:][^"<>|*?:\r\n]*', '<chemin>')
  $t = [regex]::Replace($t, '(?<![\w>/:.])/(?:home|Users|mnt|media|root)/[^"<>|*?:\r\n]*', '<chemin>')
  foreach ($n in @($Noms | Where-Object { $_ -and $_.Length -gt 1 } | Sort-Object Length -Descending)) {
    foreach ($forme in $n, [Uri]::EscapeDataString($n)) { $t = [regex]::Replace($t, '(?<!\w)' + [regex]::Escape($forme) + '(?!\w)', '<nom>', 'IgnoreCase') }
  }
  return $t
}

function Get-DernierJournal($Chemins) {
  if (![IO.Directory]::Exists($Chemins.Journaux)) { return $null }
  $f = @(Get-ChildItem -LiteralPath $Chemins.Journaux -File | Where-Object { $_.Extension -in '.log', '.txt' } | Sort-Object LastWriteTimeUtc -Descending)
  if (!$f.Count) { $f = @(Get-ChildItem -LiteralPath $Chemins.Journaux -File -Filter '*.jsonl' | Sort-Object LastWriteTimeUtc -Descending) }
  if ($f.Count) { return $f[0].FullName }
  return $null
}

function Read-FinFichier([string]$Chemin, [int]$Lignes) {
  $flux = New-Object IO.FileStream($Chemin, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
  try {
    $debut = [Math]::Max(0, $flux.Length - 65536); [void]$flux.Seek($debut, [IO.SeekOrigin]::Begin)
    $texte = (New-Object IO.StreamReader($flux, [Text.Encoding]::UTF8)).ReadToEnd()
  } finally { $flux.Dispose() }
  $l = @($texte -split "\r?\n"); if ($debut -gt 0) { $l = @($l | Select-Object -Skip 1) }
  return (@($l | Where-Object { $_ -ne '' } | Select-Object -Last $Lignes) -join "`n")
}

function New-RapportTicket($Chemins, $M, [string]$Systeme, [string[]]$Noms) {
  $versions = Get-Champ $M.Etat 'versions'; $r = $M.Reglages
  $lignes = @('**Versions**')
  if ($M.Version) { $lignes += "- LOD-FR : $($M.Version)" }
  foreach ($n in 'moteur', 'hd', 'severed', 'java', 'pack4k') { $x = Get-Champ $versions $n; $lignes += "- $n : $(if ($x) { $x } else { 'non installé' })" }
  $lignes += "- Windows : $Systeme"
  $lignes += "- réglages : mode $($r.mode), formes rondes $(if ($r.formesRondes) { 'oui' } else { 'non' }), effets HD $(if ($r.effetsHD) { 'oui' } else { 'non' }), vidéos $(if ($r.videosHD) { 'oui' } else { 'non' }), 4K $(if ((Get-Pack4K $M).Present -and $r.pack4k.actif) { @($r.pack4k.groupes) -join ' ' } else { 'non' })"
  $journal = Get-DernierJournal $Chemins
  if ($journal) { $lignes += @('', "**Fin du journal** ($([IO.Path]::GetFileName($journal)))", '```', (Read-FinFichier $journal 40).Replace('```', "'''"), '```') }
  return Hide-Prive ($lignes -join "`n") $Chemins.Racine $Noms
}

# La demande de la dernière installation. Ne regarde pas si les images existent : voir Add-Reprise.
function Read-Reprise($Chemins) {
  try { $d = Read-Json ([IO.Path]::Combine($Chemins.Journaux, 'installer.demande.json')) } catch { return $null }
  $disques = @(@(Get-Champ $d 'disques' @()) | Where-Object { $_ })
  if ($disques.Count -ne 4) { return $null }
  return $d
}
