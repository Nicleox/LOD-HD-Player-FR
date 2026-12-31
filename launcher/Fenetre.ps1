# La fenêtre du launcher. Elle affiche ce que rend Get-Vue et exécute les effets décidés par FenetreLogique.ps1. Voir CONTRAT.md.
#   Fenetre.ps1                     ouvre la fenêtre
#   Fenetre.ps1 -Relais             la rouvre dans un processus sans console, puis s'arrête (utilisé par le .cmd)
#   Fenetre.ps1 -Capture <dossier>  dessine chaque écran en PNG avec des données inventées, sans ouvrir de fenêtre
param([switch]$Relais, [string]$Capture)
$ErrorActionPreference = 'Stop'
. ([IO.Path]::Combine($PSScriptRoot, 'noyau', 'Commun.ps1'))
. ([IO.Path]::Combine($PSScriptRoot, 'FenetreLogique.ps1'))
$script:C = Get-Chemins ([IO.Path]::GetDirectoryName($PSScriptRoot))
if ($Capture) { $Capture = [IO.Path]::GetFullPath($Capture) }
[Environment]::CurrentDirectory = $script:C.Racine
Set-Location -LiteralPath $script:C.Racine

$argumentsFenetre = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-STA', '-File', [IO.Path]::Combine($script:C.Launcher, 'Fenetre.ps1'))
if ($Relais) { [void](Start-Cache $script:C $argumentsFenetre); return }

Add-Type -AssemblyName PresentationFramework, PresentationCore, WindowsBase, System.Windows.Forms
# Avant toute fenêtre, sinon Windows garde l'icône de PowerShell.
$identite = 'Nicleox.LegendOfDragoonFR'
[void](Set-Identite $identite)

$script:M = New-Modele
$script:F = $null            # la fenêtre
$script:R = $null            # Racine, son contenu
$script:Elements = @{}
$script:Vus = @{}            # dernière valeur posée, pour ce qui ne se relit pas
$script:Page = ''
$script:Anime = $false
$script:Etincelles = @()
$script:RetourFocus = $null
$script:AvisDepuis = $null
$script:Sortie = $false
$script:Poignee = [IntPtr]::Zero

function Write-JournalFenetre([string]$Texte) {
  try { New-Dossier $script:C.Journaux; [IO.File]::AppendAllText([IO.Path]::Combine($script:C.Journaux, 'fenetre.log'), "$([DateTime]::Now.ToString('s')) $Texte`r`n", (New-Object Text.UTF8Encoding($false))) } catch { }
}

# ---- Construction ----

# Lue en mémoire : un fichier gardé ouvert empêcherait une mise à jour de remplacer launcher/.
function Read-Image([string]$Nom) {
  $image = New-Object Windows.Media.Imaging.BitmapImage
  $flux = New-Object IO.MemoryStream(, [IO.File]::ReadAllBytes([IO.Path]::Combine($PSScriptRoot, 'images', $Nom)))
  $image.BeginInit(); $image.CacheOption = 'OnLoad'; $image.StreamSource = $flux; $image.EndInit(); $image.Freeze()
  return $image
}

function New-Fenetre {
  $script:F = [Windows.Markup.XamlReader]::Parse([IO.File]::ReadAllText([IO.Path]::Combine($PSScriptRoot, 'Fenetre.xaml')))
  $script:R = $script:F.FindName('Racine')
  $script:R.Resources.MergedDictionaries.Add([Windows.Markup.XamlReader]::Parse([IO.File]::ReadAllText([IO.Path]::Combine($PSScriptRoot, 'Style.xaml'))))
  $fond = New-Object Windows.Media.ImageBrush (Read-Image 'fond.jpg')
  $fond.Stretch = 'UniformToFill'; $fond.AlignmentX = 'Right'; $fond.AlignmentY = 'Center'
  $script:F.FindName('Fond').Background = $fond
  $script:R.Add_SizeChanged({ param($qui, $e) $script:F.FindName('TitreAccueil').MaxHeight = Get-HauteurTitre $e.NewSize.Height })
  $script:F.FindName('Blason').Source = Read-Image 'icone.png'
  $flux = New-Object IO.MemoryStream(, [IO.File]::ReadAllBytes([IO.Path]::Combine($PSScriptRoot, 'images', 'icone.ico')))
  $icone = [Windows.Media.Imaging.BitmapFrame]::Create($flux, 'None', 'OnLoad'); $icone.Freeze(); $script:F.Icon = $icone
}

function Get-Element([string]$Nom) {
  if (!$script:Elements.ContainsKey($Nom)) {
    $e = $script:F.FindName($Nom)
    if ($null -eq $e) { throw "Élément absent de Fenetre.xaml : $Nom" }
    $script:Elements[$Nom] = $e
  }
  return $script:Elements[$Nom]
}

# ---- Affichage ----

function New-Glissement([double]$De, [double]$A, [int]$Ms, [int]$Attente = 0) {
  # Des images clés plutôt qu'un départ retardé : pendant l'attente, l'élément doit déjà être à sa valeur de départ.
  $g = New-Object Windows.Media.Animation.DoubleAnimationUsingKeyFrames
  $douceur = New-Object Windows.Media.Animation.QuinticEase; $douceur.EasingMode = 'EaseOut'
  foreach ($t in 0, $Attente) { [void]$g.KeyFrames.Add((New-Object Windows.Media.Animation.DiscreteDoubleKeyFrame($De, [Windows.Media.Animation.KeyTime]::FromTimeSpan([TimeSpan]::FromMilliseconds($t))))) }
  [void]$g.KeyFrames.Add((New-Object Windows.Media.Animation.EasingDoubleKeyFrame($A, [Windows.Media.Animation.KeyTime]::FromTimeSpan([TimeSpan]::FromMilliseconds($Attente + $Ms)), $douceur)))
  $g.FillBehavior = 'Stop'
  return $g
}

function Show-Doucement($Element, [double]$DeX, [double]$DeY, [int]$Ms = 220, [int]$Attente = 0) {
  if (!$script:Anime) { return }
  $t = New-Object Windows.Media.TranslateTransform
  $Element.RenderTransform = $t
  $Element.BeginAnimation([Windows.UIElement]::OpacityProperty, (New-Glissement 0 1 $Ms $Attente))
  if ($DeX) { $t.BeginAnimation([Windows.Media.TranslateTransform]::XProperty, (New-Glissement $DeX 0 $Ms $Attente)) }
  if ($DeY) { $t.BeginAnimation([Windows.Media.TranslateTransform]::YProperty, (New-Glissement $DeY 0 $Ms $Attente)) }
}

# Un lecteur d'écran annonce ces textes quand ils changent.
function Send-Annonce($Element) {
  if ([string][Windows.Automation.AutomationProperties]::GetLiveSetting($Element) -eq 'Off') { return }
  $pair = [Windows.Automation.Peers.UIElementAutomationPeer]::CreatePeerForElement($Element)
  if ($pair) { $pair.RaiseAutomationEvent([Windows.Automation.Peers.AutomationEvents]::LiveRegionChanged) }
}

function Set-Barre($Barre, [double]$Valeur) {
  if (!$script:Anime -or $Valeur -le $Barre.Value) { $Barre.BeginAnimation([Windows.Controls.Primitives.RangeBase]::ValueProperty, $null); $Barre.Value = $Valeur; return }
  $g = New-Glissement $Barre.Value $Valeur 280; $g.FillBehavior = 'HoldEnd'
  $Barre.BeginAnimation([Windows.Controls.Primitives.RangeBase]::ValueProperty, $g)
}

# On ne sait pas où en est la tâche : la barre respire, pour montrer que ça travaille.
function Set-Attente($Barre, [bool]$Attend) {
  $a = $null
  if ($Attend -and $script:Anime) {
    $a = New-Object Windows.Media.Animation.DoubleAnimation(1, 0.45, (New-Object Windows.Duration([TimeSpan]::FromSeconds(1.1))))
    $a.AutoReverse = $true; $a.RepeatBehavior = [Windows.Media.Animation.RepeatBehavior]::Forever; [Windows.Media.Animation.Timeline]::SetDesiredFrameRate($a, 30)
  }
  $Barre.BeginAnimation([Windows.UIElement]::OpacityProperty, $a)
}

function Set-Vue($Vue) {
  $focus = [Windows.Input.Keyboard]::FocusedElement
  $retrouver = $null
  foreach ($cle in $Vue.Keys) {
    $i = $cle.IndexOf('.'); $nom = $cle.Substring(0, $i); $propriete = $cle.Substring($i + 1); $valeur = $Vue[$cle]
    $e = Get-Element $nom
    if ($propriete -eq 'IsChecked') { $script:Vus[$cle] = $valeur }
    if ($propriete -eq 'ItemsSource') {
      $texte = ConvertTo-Json -InputObject $valeur -Compress -Depth 6
      if ($script:Vus[$cle] -ceq $texte) { continue }
      $script:Vus[$cle] = $texte
      # Refaire une liste enlève le focus clavier de la ligne où l'on était.
      if ($focus -is [Windows.FrameworkElement] -and $focus.Tag -and $e.IsAncestorOf($focus)) { $retrouver = @{ Liste = $e; Action = [string]$focus.Tag } }
      $e.ItemsSource = $valeur
    } elseif ($propriete -eq 'Value') {
      if ($script:Vus[$cle] -ne $valeur) { $script:Vus[$cle] = $valeur; Set-Barre $e $valeur }
    } elseif ([string]$e.$propriete -cne [string]$valeur) {
      $e.$propriete = $valeur
      if ($propriete -eq 'Text') { Send-Annonce $e }
      elseif ($propriete -eq 'Tag' -and $e -is [Windows.Controls.ProgressBar]) { Set-Attente $e ($valeur -eq 'inconnu') }
      elseif ($propriete -eq 'Tag' -and $valeur -eq 'allume') { Show-Doucement $e 0 14 320 (([int]$nom.Substring(6) - 1) * 160) }
      elseif ($propriete -eq 'Visibility' -and $valeur -eq 'Visible') {
        switch ($nom) { 'Dialogue' { Show-Doucement (Get-Element 'DialogueCadre') 0 12 } 'Volet' { Show-Doucement (Get-Element 'VoletCadre') 60 0 280 } 'Avis' { Show-Doucement $e 0 -12 } }
      }
    }
  }
  if ($retrouver) { $script:R.UpdateLayout(); Set-FocusAction $retrouver.Liste $retrouver.Action }
}

function Set-FocusAction($Parent, [string]$Action) {
  for ($i = 0; $i -lt [Windows.Media.VisualTreeHelper]::GetChildrenCount($Parent); $i++) {
    $enfant = [Windows.Media.VisualTreeHelper]::GetChild($Parent, $i)
    if ($enfant -is [Windows.Controls.Primitives.ButtonBase] -and [string]$enfant.Tag -ceq $Action) { [void]$enfant.Focus(); return }
    Set-FocusAction $enfant $Action
  }
}

function Update-Fenetre {
  $calque = if ($script:M.Dialogue) { 'Dialogue' } elseif ($script:M.Volet) { 'Volet' } else { '' }
  $avant = $script:Vus['calque']; $script:Vus['calque'] = $calque
  if ($calque -and !$avant) { $script:RetourFocus = [Windows.Input.Keyboard]::FocusedElement }
  Set-Vue (Get-Vue $script:M)
  if ($calque -and $calque -ne $avant) {
    # Après la mise en page : les boutons du calque n'existent qu'à ce moment.
    $cible = Get-Element $calque
    $script:R.UpdateLayout()
    [void]$cible.MoveFocus((New-Object Windows.Input.TraversalRequest([Windows.Input.FocusNavigationDirection]::First)))
  } elseif (!$calque -and $avant -and $script:RetourFocus) { [void]$script:RetourFocus.Focus(); $script:RetourFocus = $null }
  if ($script:M.Page -ne $script:Page) {
    $script:Page = $script:M.Page
    $nom = @{ chargement = 'PageChargement'; disques = 'PageDisques'; options = 'PageOptions'; installation = 'PageInstallation'; accueil = 'PageAccueil'; maj = 'PageMaj'; pack4k = 'Page4K'; cine = 'PageCine'; outils = 'PageOutils' }[$script:Page]
    $p = Get-Element $nom
    foreach ($z in @($p) + @(if ($p -is [Windows.Controls.Panel]) { $p.Children })) { if ($z -is [Windows.Controls.ScrollViewer]) { $z.ScrollToTop() } }
    Show-Doucement $p 0 10
  }
  if ($script:Vus['avis'] -cne $script:M.Avis) { $script:Vus['avis'] = $script:M.Avis; $script:AvisDepuis = if ($script:M.Avis) { [DateTime]::UtcNow } else { $null } }
  Set-Etincelles
}

# Des braises qui montent devant le paysage, seulement sur l'accueil et pendant l'installation.
function New-Etincelles([double]$Largeur, [double]$Hauteur) {
  $hasard = New-Object Random 11
  $toile = Get-Element 'Braises'
  $script:Etincelles = @(foreach ($n in 1..18) {
    $d = 2 + $hasard.NextDouble() * 3.5
    $e = New-Object Windows.Shapes.Ellipse
    $e.Width = $d; $e.Height = $d
    $e.Fill = New-Object Windows.Media.SolidColorBrush ([Windows.Media.ColorConverter]::ConvertFromString($(if ($n % 3) { '#FFC06A' } else { '#FF8A5C' })))
    $e.Opacity = 0.35 + $hasard.NextDouble() * 0.5
    [Windows.Controls.Canvas]::SetLeft($e, $Largeur * (0.35 + 0.65 * $hasard.NextDouble()))
    [Windows.Controls.Canvas]::SetTop($e, $Hauteur * (0.2 + 0.75 * $hasard.NextDouble()))
    $e.RenderTransform = New-Object Windows.Media.TranslateTransform
    [void]$toile.Children.Add($e)
    @{ Forme = $e; Duree = 9 + $hasard.NextDouble() * 10; Derive = -30 + $hasard.NextDouble() * 60; Lumiere = $e.Opacity }
  })
}

function Set-Etincelles {
  $montrer = $script:M.Page -in 'accueil', 'chargement', 'installation'
  $toile = Get-Element 'Braises'
  $toile.Visibility = if ($montrer) { 'Visible' } else { 'Collapsed' }
  $bouger = $montrer -and $script:Anime -and $script:F.WindowState -ne 'Minimized'
  if ($script:Vus['braises'] -eq $bouger) { return }
  $script:Vus['braises'] = $bouger
  foreach ($b in $script:Etincelles) {
    $y = $null; $x = $null; $o = $null
    if ($bouger) {
      $duree = New-Object Windows.Duration([TimeSpan]::FromSeconds($b.Duree))
      $y = New-Object Windows.Media.Animation.DoubleAnimation(60, -160, $duree); $x = New-Object Windows.Media.Animation.DoubleAnimation(0, $b.Derive, $duree)
      $o = New-Object Windows.Media.Animation.DoubleAnimationUsingKeyFrames; $o.Duration = $duree
      foreach ($k in @(0, 0), @(0.25, $b.Lumiere), @(0.7, $b.Lumiere), @(1, 0)) { [void]$o.KeyFrames.Add((New-Object Windows.Media.Animation.LinearDoubleKeyFrame($k[1], [Windows.Media.Animation.KeyTime]::FromPercent($k[0])))) }
      foreach ($a in $x, $y, $o) { $a.RepeatBehavior = [Windows.Media.Animation.RepeatBehavior]::Forever; [Windows.Media.Animation.Timeline]::SetDesiredFrameRate($a, 30) }
    }
    $b.Forme.RenderTransform.BeginAnimation([Windows.Media.TranslateTransform]::YProperty, $y)
    $b.Forme.RenderTransform.BeginAnimation([Windows.Media.TranslateTransform]::XProperty, $x)
    $b.Forme.BeginAnimation([Windows.UIElement]::OpacityProperty, $o)
  }
}

# ---- Captures ----

if ($Capture) {
  . ([IO.Path]::Combine($PSScriptRoot, 'tests', 'Scenes.ps1'))
  New-Dossier $Capture
  New-Fenetre
  $script:F.Content = $null
  New-Etincelles 1180 740
  foreach ($scene in Get-Scenes) {
    $script:M = $scene.Modele; $script:Page = ''
    Set-Vue (Get-Vue $script:M); Set-Etincelles
    $script:R.Width = $scene.Largeur; $script:R.Height = $scene.Hauteur
    # Deux passages : l'accueil règle sa hauteur sur la zone visible, connue après le premier.
    foreach ($n in 1, 2) {
      $script:R.Measure((New-Object Windows.Size($scene.Largeur, $scene.Hauteur)))
      $script:R.Arrange((New-Object Windows.Rect(0, 0, $scene.Largeur, $scene.Hauteur)))
      $script:R.UpdateLayout()
      [void]$script:R.Dispatcher.Invoke([Windows.Threading.DispatcherPriority]::ContextIdle, [Action] { })
    }
    foreach ($p in (Get-Element 'Pages').Children) { foreach ($z in @($p) + @(if ($p -is [Windows.Controls.Panel]) { $p.Children })) { if ($z -is [Windows.Controls.ScrollViewer]) { if ($scene.Bas) { $z.ScrollToEnd() } else { $z.ScrollToTop() } } } }
    $script:R.UpdateLayout()
    $image = New-Object Windows.Media.Imaging.RenderTargetBitmap([int]($scene.Largeur * $scene.Echelle), [int]($scene.Hauteur * $scene.Echelle), (96 * $scene.Echelle), (96 * $scene.Echelle), [Windows.Media.PixelFormats]::Pbgra32)
    $image.Render($script:R)
    $png = New-Object Windows.Media.Imaging.PngBitmapEncoder
    [void]$png.Frames.Add([Windows.Media.Imaging.BitmapFrame]::Create($image))
    $sortieImage = [IO.File]::Create([IO.Path]::Combine($Capture, $scene.Nom + '.png'))
    try { $png.Save($sortieImage) } finally { $sortieImage.Dispose() }
    [Console]::Out.WriteLine($scene.Nom)
  }
  return
}

# ---- Effets ----

function Show-Erreur([Exception]$Erreur) {
  Write-JournalFenetre ([string]$Erreur)
  $script:M.Dialogue = New-Dialogue 'Le launcher a eu un problème' $Erreur.Message 'Ferme-le puis rouvre-le. Si ça recommence, copie un rapport depuis la page Outils.' @(New-Bouton 'Fermer' 'dialogue-fermer' 'principal')
  try { Update-Fenetre } catch { Write-JournalFenetre ([string]$_.Exception) }
}

function Open-Chemin([string]$Chemin) {
  $info = New-Object Diagnostics.ProcessStartInfo($Chemin); $info.UseShellExecute = $true
  [void][Diagnostics.Process]::Start($info)
}

function Read-Dossier([string]$Depart) {
  $choix = New-Object Windows.Forms.FolderBrowserDialog
  $choix.Description = 'Choisis le dossier qui contient tes 4 disques.'; $choix.ShowNewFolderButton = $false
  if ($Depart) { $choix.SelectedPath = $Depart }
  # Sans propriétaire, la boîte peut s'ouvrir derrière la fenêtre.
  $parent = New-Object Windows.Forms.NativeWindow
  $parent.AssignHandle((New-Object Windows.Interop.WindowInteropHelper($script:F)).Handle)
  try { if ($choix.ShowDialog($parent) -eq 'OK') { return $choix.SelectedPath } } finally { $parent.ReleaseHandle(); $choix.Dispose() }
  return $null
}

function Read-Zip {
  $choix = New-Object Microsoft.Win32.OpenFileDialog
  $choix.Title = 'Choisis le fichier des décors 4K'; $choix.Filter = 'Archive ZIP (*.zip)|*.zip|Tous les fichiers (*.*)|*.*'
  $bureau = [Environment]::GetFolderPath('UserProfile'); $recus = [IO.Path]::Combine($bureau, 'Downloads'); if ([IO.Directory]::Exists($recus)) { $choix.InitialDirectory = $recus }
  if (!$choix.ShowDialog($script:F)) { return $null }
  return @{ Chemin = $choix.FileName; Octets = (New-Object IO.FileInfo($choix.FileName)).Length }
}

# La place demandée ne compte déjà plus ce qui est téléchargé.
function Get-PlaceLibre { return [long](New-Object IO.DriveInfo([IO.Path]::GetPathRoot($script:C.Racine))).AvailableFreeSpace }

function Invoke-Effets($Effets) {
  foreach ($e in @($Effets)) {
    if (!$e) { continue }
    switch ($e.Type) {
      'tache' {
        try { Start-TacheFenetre $script:C $e.Valeur }
        catch {
          Write-JournalFenetre ([string]$_.Exception)
          $e.Valeur.Fin = [pscustomobject]@{ type = 'erreur'; code = 'demarrage'; texte = 'L''opération n''a pas pu démarrer.'; aide = "Vérifie que ton antivirus ne bloque pas le dossier du jeu. ($($_.Exception.Message))" }
          Invoke-Effets (Complete-Tache $script:M $e.Valeur)
        }
      }
      'annuler' { Request-Annulation $e.Valeur }
      'place' { $script:M.PlaceLibre = Get-PlaceLibre }
      'choisir-dossier' { $d = Read-Dossier $e.Valeur; if ($d) { Invoke-Effets (Invoke-Action $script:M 'dossier-choisi' $d) } }
      'choisir-fichier' { $z = Read-Zip; if ($z) { Invoke-Effets (Invoke-Action $script:M 'fichier-choisi' $z) } }
      'ouvrir-adresse' { if ([string]$e.Valeur -match '^https://[^\s"]+$') { Open-Chemin $e.Valeur } }
      'ouvrir-dossier' {
        $d = if ($e.Valeur -eq 'journaux') { $script:C.Journaux } else { [IO.Path]::Combine($script:C.Etat, 'saves') }
        New-Dossier $d; Open-Chemin $d
      }
      'ouvrir-journal' {
        $j = [string]$e.Valeur; if (!$j -or ![IO.File]::Exists($j)) { $j = Get-DernierJournal $script:C }
        if ($j) { [void](Start-Process -FilePath 'notepad.exe' -ArgumentList (ConvertTo-LigneCommande $j)) } else { New-Dossier $script:C.Journaux; Open-Chemin $script:C.Journaux } }
      'copier-rapport' {
        $noms = @($env:USERNAME, $env:COMPUTERNAME, $env:USERDOMAIN, [IO.Path]::GetFileName([Environment]::GetFolderPath('UserProfile')))
        $texte = New-RapportTicket $script:C $script:M ([Environment]::OSVersion.Version.ToString()) $noms
        # Un autre programme peut tenir le presse-papiers un instant.
        [Windows.Forms.Clipboard]::SetDataObject($texte, $true, 10, 100)
        [void](Invoke-Action $script:M 'rapport-copie')
      }
      'reduire' { $script:F.WindowState = 'Minimized' }
      'agrandir' { $script:F.WindowState = if ($script:F.WindowState -eq 'Maximized') { 'Normal' } else { 'Maximized' } }
      'restaurer' { Show-Devant }
      'relancer' { $script:Sortie = $true; $script:Reveil.Dispose(); [void](Start-Cache $script:C $argumentsFenetre); $script:F.Close() }
      'fermer' { $script:Sortie = $true; $script:F.Close() }
    }
  }
}

function Invoke-Clic([string]$Action, $Valeur = $null) {
  try { Invoke-Effets (Invoke-Action $script:M $Action $Valeur); if (!$script:Sortie) { Update-Fenetre } } catch { Show-Erreur $_.Exception }
}

function Show-Devant {
  if ($script:F.WindowState -eq 'Minimized') { [Windows.SystemCommands]::RestoreWindow($script:F) }
  # Windows refuse parfois Activate à un programme qui n'a pas la main : passer un instant devant tout règle ça.
  $script:F.Topmost = $true; [void]$script:F.Activate(); $script:F.Topmost = $false
}

# ---- Ouverture ----

# Une seule fenêtre par dossier de jeu : la deuxième réveille la première, puis s'arrête.
$sha = [Security.Cryptography.SHA256]::Create()
$nomReveil = 'Local\LOD-FR-' + [BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($script:C.Racine.ToUpperInvariant())), 0, 8).Replace('-', '')
$premier = $false
$script:Reveil = New-Object Threading.EventWaitHandle($false, [Threading.EventResetMode]::AutoReset, $nomReveil, [ref]$premier)
if (!$premier) { [void]$script:Reveil.Set(); $script:Reveil.Dispose(); return }

try {
  New-Fenetre
  $zone = [Windows.SystemParameters]::WorkArea
  $script:F.MinWidth = [Math]::Min($script:F.MinWidth, $zone.Width); $script:F.MinHeight = [Math]::Min($script:F.MinHeight, $zone.Height)
  $script:F.Width = [Math]::Min($script:F.Width, $zone.Width); $script:F.Height = [Math]::Min($script:F.Height, $zone.Height)
  # Réglage Windows « Effets d'animation ».
  $script:Anime = [Windows.SystemParameters]::ClientAreaAnimation
  New-Etincelles $script:F.Width $script:F.Height

  $script:F.AddHandler([Windows.Controls.Primitives.ButtonBase]::ClickEvent, [Windows.RoutedEventHandler] { param($s, $e) $script:Bascule = $null; if ($e.OriginalSource.Tag) { $e.Handled = $true; Invoke-Clic ([string]$e.OriginalSource.Tag) } })
  # Un lecteur d'écran n'envoie que Checked ou Unchecked. À la souris et au clavier, Click suit aussitôt et enlève cette attente.
  $bascule = [Windows.RoutedEventHandler] {
    param($s, $e)
    $b = $e.OriginalSource
    if (!(Test-Bascule $script:M $script:Vus $b.GetType().Name $b.Name ([string]$b.Tag) ([bool]$b.IsChecked) $b.DataContext)) { return }
    $script:Bascule = [string]$b.Tag
    [void]$script:F.Dispatcher.BeginInvoke([Windows.Threading.DispatcherPriority]::Input, [Action] { $a = $script:Bascule; $script:Bascule = $null; if ($a) { Invoke-Clic $a } })
  }
  foreach ($evenement in [Windows.Controls.Primitives.ToggleButton]::CheckedEvent, [Windows.Controls.Primitives.ToggleButton]::UncheckedEvent) { $script:F.AddHandler($evenement, $bascule) }
  $script:F.Add_PreviewKeyDown({ param($s, $e) if ($e.Key -eq 'Escape' -and ($script:M.Dialogue -or $script:M.Volet)) { $e.Handled = $true; Invoke-Clic 'echap' } })
  $script:F.Add_Closing({
    param($s, $e)
    if ($script:Sortie) { return }
    # Sans tâche en cours, on laisse fermer tout de suite : annuler bloquerait l'arrêt de Windows.
    if (@(Invoke-Action $script:M 'fermer').Count) { $script:Sortie = $true } else { $e.Cancel = $true; [void]$script:F.Dispatcher.BeginInvoke([Action] { Update-Fenetre }) }
  })
  $script:F.Add_SourceInitialized({
    $script:Poignee = (New-Object Windows.Interop.WindowInteropHelper $script:F).Handle
    [void](Set-Bouton $script:Poignee $identite "`"$([IO.Path]::Combine($script:C.Racine, 'Legend of Dragoon FR.cmd'))`"" 'Legend of Dragoon FR' "$([IO.Path]::Combine($PSScriptRoot, 'images', 'icone.ico')),0")
  })
  # Après la question posée plus haut : la fermeture peut avoir été refusée.
  $script:F.Add_Closing({ param($s, $e) if (!$e.Cancel) { [void](Set-Bouton $script:Poignee) } })
  $script:F.Add_StateChanged({
    # Agrandie, une fenêtre à cadre maison déborde de l'écran de la largeur du cadre.
    $script:R.Margin = New-Object Windows.Thickness $(if ($script:F.WindowState -eq 'Maximized') { 7 } else { 0 })
    Set-Etincelles
  })
  $script:F.Add_DragOver({ param($s, $e) $e.Effects = if ($script:M.Page -eq 'disques' -and $e.Data.GetDataPresent('FileDrop')) { 'Link' } else { 'None' }; $e.Handled = $true })
  $script:F.Add_Drop({ param($s, $e)
    if ($script:M.Page -ne 'disques' -or !$e.Data.GetDataPresent('FileDrop')) { return }
    $chemin = @($e.Data.GetData('FileDrop'))[0]
    if ([IO.File]::Exists($chemin)) { $chemin = [IO.Path]::GetDirectoryName($chemin) }
    Invoke-Clic 'dossier-choisi' $chemin
  })
  # De retour dans la fenêtre après avoir fait de la place : on la mesure à nouveau.
  $script:F.Add_Activated({ if ($script:M.Page -eq 'options') { Invoke-Clic 'place' } })
  $script:F.Dispatcher.Add_UnhandledException({ param($s, $e) $e.Handled = $true; Show-Erreur $e.Exception })

  $horloge = New-Object Windows.Threading.DispatcherTimer
  $horloge.Interval = [TimeSpan]::FromMilliseconds(200)
  $horloge.Add_Tick({
    try {
      if ($script:Sortie) { return }
      if ($script:Reveil.WaitOne(0)) { Show-Devant }
      $avance = Update-Taches $script:C $script:M
      if ($avance.Effets.Count) { Invoke-Effets $avance.Effets }
      if ($script:Sortie) { return }
      $avisFini = $script:AvisDepuis -and ([DateTime]::UtcNow - $script:AvisDepuis).TotalSeconds -gt 6
      if ($avisFini) { [void](Invoke-Action $script:M 'avis-fini') }
      if ($avance.Change -or $avisFini -or $script:M.FermerApres) { Update-Fenetre }
    } catch { Show-Erreur $_.Exception }
  })

  $script:F.Add_Loaded({
    Show-Devant
    $script:M.DerniereDemande = Read-Reprise $script:C
    try { $script:M.Version = [string](Get-Champ (Read-Json $script:C.Versions) 'version' '') } catch { }
    Clear-Suivi $script:C
    Invoke-Effets (Add-Tache $script:M 'etat')
    Update-Fenetre
    $horloge.Start()
  })
  Update-Fenetre
  [void]$script:F.ShowDialog()
  $horloge.Stop()
} catch {
  Write-JournalFenetre ([string]$_.Exception)
  [void][Windows.MessageBox]::Show("Le launcher n'a pas pu s'ouvrir.`n`n$($_.Exception.Message)`n`nDétail : journaux\fenetre.log", 'Legend of Dragoon FR', 'OK', 'Error')
  exit 1
} finally { $script:Reveil.Dispose() }
