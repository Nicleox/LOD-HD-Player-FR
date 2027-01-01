# Lance Java : le jeu, le contrôle du moteur et la lecture des disques. Voir CONTRAT.md.

function ConvertTo-Base64Utf8([string]$Texte) { return [Convert]::ToBase64String($script:Utf8.GetBytes($Texte)) }

# ProcessStartInfo de Windows PowerShell 5.1 ne prend qu'une ligne : règles de guillemets des programmes Windows.
function Format-Argument([string]$Valeur) {
  if ($Valeur -cmatch '^[^\s"]+$') { return $Valeur }
  return '"' + (($Valeur -creplace '(\\*)"', '$1$1\"') -creplace '(\\+)$', '$1$1') + '"'
}

function Get-CheminJava($Chemins, [string]$Version) { return Join-Sur (Get-DossierVersion $Chemins 'java' $Version) 'bin/java.exe' }

# Un nouveau journal. Garde les dix derniers du même nom.
function New-Journal($Chemins, [string]$Nom) {
  New-Dossier $Chemins.Journaux
  $anciens = @([IO.Directory]::GetFiles($Chemins.Journaux, "$Nom-*.log") | Where-Object { [IO.Path]::GetFileName($_) -cmatch '-\d{8}-\d{6}-\d{3}\.log$' } | Sort-Object -Descending)
  for ($n = 9; $n -lt $anciens.Count; $n++) { try { [IO.File]::Delete($anciens[$n]) } catch [IO.IOException] { } }
  return [IO.Path]::Combine($Chemins.Journaux, "$Nom-$([DateTime]::Now.ToString('yyyyMMdd-HHmmss-fff', [Globalization.CultureInfo]::InvariantCulture)).log")
}

function Test-Ascii([string]$Texte) { return $Texte -cmatch '^[\x20-\x7e]+$' }

# Le nom court (8.3) de Windows désigne le même dossier sans accent.
function Get-CheminCourt([string]$Dossier) {
  try { return (New-Object -ComObject Scripting.FileSystemObject).GetFolder($Dossier).ShortPath } catch { return $Dossier }
}

# Les bibliothèques natives du jeu peuvent refuser de se charger depuis un chemin accentué.
function Get-TmpJava([string]$Dossier) {
  $tmp = [IO.Path]::Combine($Dossier, '.launch', 'tmp')
  New-Dossier $tmp
  if (Test-Ascii $tmp) { return @{ Option = '.launch/tmp'; Chemin = $tmp; Externe = $false; Cache = '.launch/javacpp' } }
  $court = Get-CheminCourt $tmp
  if (Test-Ascii $court) { return @{ Option = $court; Chemin = $court; Externe = $false; Cache = [IO.Path]::Combine([IO.Path]::GetDirectoryName($court), 'javacpp') } }
  $temp = Get-CheminCourt ([IO.Path]::GetTempPath().TrimEnd('\', '/'))
  if (!(Test-Ascii $temp)) { return @{ Option = '.launch/tmp'; Chemin = $tmp; Externe = $false; Cache = $null } }
  $externe = [IO.Path]::Combine($temp, 'lod-fr-' + [Guid]::NewGuid().ToString('N'))
  New-Dossier $externe
  return @{ Option = $externe; Chemin = $externe; Externe = $true; Cache = $null }
}

function Get-OptionsJava([string]$Memoire) {
  return @(
    '-Dlod.discs=french', '-Duser.language=fr', '-Duser.country=FR', '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8',
    '--add-opens=java.base/java.util=ALL-UNNAMED', '--add-exports=java.base/jdk.internal.misc=ALL-UNNAMED', '--enable-native-access=ALL-UNNAMED',
    '-Dlog4j2.configurationFile=log4j2.xml', '-Djoml.nounsafe=true', "-Xmx$Memoire"
  )
}

# Relatif au dossier courant (etat ou disques.tmp, tous deux sous la racine) : aucun accent dans la ligne de commande.
function Get-Classpath([string]$VersionMoteur, [string]$VersionHd) { return "../moteur/$VersionMoteur/lod-fr.jar$([IO.Path]::PathSeparator)../hd/$VersionHd/runtime/lib/*" }

function Open-Journal([string]$Chemin) { return New-Object IO.StreamWriter($Chemin, $false, $script:Utf8) }

<#
Lance Java dans $Dossier, copie sa sortie dans $Journal et attend la fin. Rend {code, lignes (les 200 dernières)}.
$Rappels : Debut reçoit le processus, Ligne reçoit chaque ligne, Battement est appelé plusieurs fois par seconde.
$Rappels.Annulable à $false : une annulation ou un incident ici n'arrête plus Java.
#>
function Invoke-Java([string]$Java, [string]$Dossier, [string[]]$Arguments, [string]$Journal, [hashtable]$Rappels = @{}) {
  if (!$Rappels.ContainsKey('Annulable')) { $Rappels.Annulable = $true }
  $tmp = Get-TmpJava $Dossier
  $i = New-Object Diagnostics.ProcessStartInfo($Java)
  # Le décodeur vidéo du jeu dépose sinon ses fichiers dans le profil Windows.
  $dossiers = @("-Djava.io.tmpdir=$($tmp.Option)") + @(if ($tmp.Cache) { "-Dorg.bytedeco.javacpp.cachedir=$($tmp.Cache)" })
  $i.Arguments = ($dossiers + $Arguments | ForEach-Object { Format-Argument $_ }) -join ' '
  $i.WorkingDirectory = $Dossier
  $i.UseShellExecute = $false
  $i.CreateNoWindow = $true
  $i.RedirectStandardOutput = $true
  $i.RedirectStandardError = $true
  $i.StandardOutputEncoding = $script:Utf8
  $i.StandardErrorEncoding = $script:Utf8
  foreach ($nom in 'JAVA_TOOL_OPTIONS', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS', 'CLASSPATH') { $i.EnvironmentVariables.Remove($nom) }
  $i.EnvironmentVariables['TEMP'] = $tmp.Chemin
  $i.EnvironmentVariables['TMP'] = $tmp.Chemin
  $lignes = New-Object System.Collections.Generic.Queue[string]
  $p = $null
  $ecrit = @{ Flux = Open-Journal $Journal }
  # Disque plein : on se passe du journal. Cesser d'attendre Java libérerait le verrou pendant une partie.
  $noter = {
    param($geste)
    if (!$ecrit.Flux) { return }
    try { & $geste $ecrit.Flux }
    catch {
      try { $ecrit.Flux.Dispose() } catch { }
      $ecrit.Flux = $null
      try { Write-Suivi 'attention' @{ texte = 'Le journal ne peut plus être écrit, le disque est peut-être plein.' } } catch { }
    }
  }
  try {
    Test-Annulation
    try { $p = [Diagnostics.Process]::Start($i) }
    catch { Stop-Tache 'java' "Java ne démarre pas : $($_.Exception.GetBaseException().Message)" 'Un antivirus bloque peut-être Java : regarde son historique, puis recommence.' }
    if ($Rappels.ContainsKey('Debut')) { & $Rappels.Debut $p }
    $lecteurs = @($p.StandardOutput, $p.StandardError)
    $attentes = @($lecteurs[0].ReadLineAsync(), $lecteurs[1].ReadLineAsync())
    while ($true) {
      $recu = $false
      foreach ($n in 0, 1) {
        for ($k = 0; $k -lt 500 -and $attentes[$n] -and $attentes[$n].IsCompleted; $k++) {
          $recu = $true
          $ligne = $attentes[$n].Result
          if ($null -eq $ligne) { $attentes[$n] = $null; break }
          $ligne = $ligne -creplace '\x1b\[[0-9;]*m', ''
          & $noter { param($f) $f.WriteLine($ligne) }
          $lignes.Enqueue($ligne)
          if ($lignes.Count -gt 200) { [void]$lignes.Dequeue() }
          if ($Rappels.ContainsKey('Ligne')) { & $Rappels.Ligne $ligne }
          $attentes[$n] = $lecteurs[$n].ReadLineAsync()
        }
      }
      & $noter { param($f) $f.Flush() }
      if ($Rappels.ContainsKey('Battement')) { & $Rappels.Battement }
      if ($Rappels.Annulable) { Test-Annulation }
      if ($recu) { continue }
      $restantes = [Threading.Tasks.Task[]]@($attentes | Where-Object { $_ })
      if (!$restantes.Count) { break }
      # Java fini mais sortie encore ouverte : un autre programme l'a héritée, inutile de l'attendre.
      if ([Threading.Tasks.Task]::WaitAny($restantes, 200) -lt 0 -and $p.HasExited) { break }
    }
    $p.WaitForExit()
    return @{ code = $p.ExitCode; lignes = $lignes.ToArray() }
  } finally {
    & $noter { param($f) $f.Dispose() }
    if ($p) {
      if ($Rappels.Annulable -and !$p.HasExited) { try { $p.Kill(); [void]$p.WaitForExit(10000) } catch [InvalidOperationException] { } }
      $p.Dispose()
    }
    if ($tmp.Externe) { Remove-Item -LiteralPath $tmp.Chemin -Recurse -Force -ErrorAction SilentlyContinue }
  }
}

# La raison donnée par le moteur, en anglais. Pour l'afficher : Format-RaisonMoteur.
function Get-RaisonMoteur([string[]]$Lignes) {
  foreach ($motif in 'preflight failure: (.+)$', '^Caused by: (.+)$', '^Exception in thread "[^"]*" (.+)$') {
    foreach ($l in $Lignes) { if ($l -cmatch $motif) { return $Matches[1] } }
  }
  return ''
}

function Get-ArgumentsMoteur($Chemins, $Versions, [string]$Mode, [string[]]$Options) {
  $runtime = [IO.Path]::Combine((Get-DossierVersion $Chemins 'hd' $Versions.hd), 'runtime')
  return @(Get-OptionsJava '4g') + $Options + @('-cp', (Get-Classpath $Versions.moteur $Versions.hd), 'legend.game.release.ReleaseRuntime',
    (ConvertTo-Base64Utf8 $runtime), (ConvertTo-Base64Utf8 $Chemins.Etat), (ConvertTo-Base64Utf8 $Chemins.Fichiers), $Mode)
}

# La même en français. Ce qu'on ne sait pas traduire reste dans le journal : un conseil en anglais viserait parfois un bouton absent.
function Format-RaisonMoteur([string]$Raison) {
  $r = $Raison -creplace '^([\w.$]+(Exception|Error): )+', ''
  if ($r -cmatch '^Expected (\d+) extracted files, found (\d+)') { return "Il y a $($Matches[2]) fichiers au lieu de $($Matches[1])." }
  if ($r -cmatch '^Missing or changed release file: (.+)$' -or $r -cmatch '^(.+?) is (missing or )?damaged\b') {
    # Un chemin complet montrerait des dossiers personnels : seulement le nom.
    $f = $Matches[1]; if ($f -cmatch '^([A-Za-z]:|[\\/])') { $f = ($f -split '[\\/]')[-1] }
    return "Le fichier « $f » manque ou a changé."
  }
  if ($r -cmatch '^Move the (\w+) directory outside release state') { return "Le dossier « $($Matches[1]) » n'a rien à faire dans le dossier etat : déplace-le ailleurs." }
  if ($r -cmatch '^Remove the linked or special entry from release state: (.+)$') { return "« $(($Matches[1] -split '[\\/]')[-1]) », dans le dossier etat, est un lien : enlève-le." }
  if ($r -cmatch '^The extracted files in .+ are out of date') { return "Les données des disques viennent d'une autre version." }
  return 'La raison est dans le journal, en anglais.'
}

# Demande au moteur de contrôler ce qu'il lira au lancement, sans ouvrir le jeu.
function Test-Moteur($Chemins, $Versions, [string]$Mode) {
  $journal = New-Journal $Chemins 'controle'
  $r = Invoke-Java (Get-CheminJava $Chemins $Versions.java) $Chemins.Etat (@(Get-ArgumentsMoteur $Chemins $Versions $Mode @()) + '--verify-only') $journal
  return @{ ok = $r.code -eq 0; raison = Get-RaisonMoteur $r.lignes; journal = $journal }
}

# Les corrections de scripts déjà appliquées aux données des disques : <version moteur>|<version hd>.
function Get-MarqueScripts($Versions) { return "$($Versions.moteur)|$($Versions.hd)" }
function Write-MarqueScripts([string]$Files, $Versions) { Write-Atomique ([IO.Path]::Combine($Files, 'patches', 'moteur.txt')) ($script:Utf8.GetBytes((Get-MarqueScripts $Versions))) }

# Le jeu n'applique ces corrections qu'à la lecture des disques : une nouvelle version doit les remettre. Peut être coupé et relancé.
function Update-Scripts($Chemins, $Versions) {
  $marque = [IO.Path]::Combine($Chemins.Fichiers, 'patches', 'moteur.txt')
  if ([IO.File]::Exists($marque) -and [IO.File]::ReadAllText($marque) -ceq (Get-MarqueScripts $Versions)) { return }
  Write-Suivi 'info' @{ texte = 'Mise à jour des corrections du jeu...' }
  $journal = New-Journal $Chemins 'corrections'
  $arguments = @(Get-OptionsJava '4g') + @('-cp', (Get-Classpath $Versions.moteur $Versions.hd), 'legend.game.release.FrenchScripts', (ConvertTo-Base64Utf8 $Chemins.Fichiers))
  # Avant de commencer : coupé au milieu, ce travail laisse des scripts sans corrections, et l'ancienne marque mentirait après un retour en arrière.
  Assert-SansLien $marque
  Invoke-Patient { if ([IO.File]::Exists($marque)) { [IO.File]::Delete($marque) } }
  $r = Invoke-Java (Get-CheminJava $Chemins $Versions.java) $Chemins.Etat $arguments $journal
  if ($r.code -ne 0) { Stop-Tache 'corrections' "La mise à jour des corrections du jeu a échoué. Le jeu n'a pas été lancé." "Lance « Vérifier et réparer », puis recommence. $(Format-RaisonMoteur (Get-RaisonMoteur $r.lignes))`nJournal : $journal" }
  Write-MarqueScripts $Chemins.Fichiers $Versions
}

function Start-Jeu($Chemins, $Demande) {
  $i = Read-Installation $Chemins
  $v = $i.versions
  if (!$i.disques -or !$v.moteur -or !$v.hd -or !$v.java) { Stop-Tache 'pas-installe' "Le jeu n'est pas encore installé." "Lance d'abord l'installation." }
  if (!(Test-Composant $Chemins 'java' $v.java) -or !(Test-Composant $Chemins 'moteur' $v.moteur) -or !(Test-Composant $Chemins 'hd' $v.hd) -or !(Test-DonneesDisques $Chemins) -or ![IO.File]::Exists([IO.Path]::Combine($Chemins.Etat, '.hd-state-v1'))) {
    Stop-Tache 'incomplet' 'Il manque des fichiers du jeu.' "Relance l'installation : elle ne refera que ce qui manque. Tes sauvegardes sont gardées."
  }
  $reglages = Get-Reglages $Chemins
  $mode = Get-Champ $Demande 'mode' $reglages.mode
  if ('hd', 'origine' -cnotcontains $mode) { Stop-Tache 'mode' "Mode de jeu inconnu : $mode" }
  $options = @()
  if ($mode -ceq 'hd') {
    if ($reglages.effetsHD) { $options += '-Dhdbattle.effects=math' }
    if ($reglages.formesRondes) { $options += '-Dlod.smooth=true' }
    if (Get-Command 'Get-Options4K' -CommandType Function -ErrorAction SilentlyContinue) { $options += @(Get-Options4K $Chemins $reglages) }
  }
  if (!$reglages.videosHD) { $options += '-Dlod.videos=false' }
  Update-Scripts $Chemins $v
  $moteur = if ($mode -ceq 'hd') { 'hd' } else { 'native' }
  $journal = New-Journal $Chemins 'jeu'
  $rappels = @{ Annulable = $true }
  $rappels.Debut = { param($p) Write-Suivi 'jeu' @{ pid = $p.Id }; Write-Suivi 'info' @{ texte = 'Contrôle des fichiers, puis ouverture du jeu.' } }
  # Une partie commencée ne se coupe pas : elle pourrait ne pas être sauvegardée.
  $rappels.Ligne = { param($ligne) if ($ligne -ceq 'Starting game...') { $rappels.Annulable = $false } }
  $r = Invoke-Java (Get-CheminJava $Chemins $v.java) $Chemins.Etat (Get-ArgumentsMoteur $Chemins $v $moteur $options) $journal $rappels
  if ($r.code -ne 0) {
    if ($rappels.Annulable) { Stop-Tache 'jeu-refuse' "Le jeu n'a pas démarré : un fichier manque ou a changé." "Lance « Vérifier et réparer ». $(Format-RaisonMoteur (Get-RaisonMoteur $r.lignes))`nJournal : $journal" }
    Stop-Tache 'jeu' "Le jeu s'est arrêté à cause d'une erreur." "Journal : $journal"
  }
  return [ordered]@{ code = 0 }
}
