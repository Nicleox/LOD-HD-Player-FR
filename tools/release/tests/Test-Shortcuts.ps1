#requires -Version 5.1
# Optional shortcuts and "open the Player folder": the question, what gets made, what is left alone, refresh and uninstall.
# The Desktop and Start menu are folders inside the scratch folder; the real ones are never read or written.
param([Parameter(Mandatory)][string]$Scratch)
$ErrorActionPreference = 'Stop'
$release = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'Test-Folder.ps1')
Assert-TestFolder $Scratch
$Scratch = [IO.Path]::GetFullPath($Scratch)
if (Test-Path -LiteralPath $Scratch) { throw 'Choose an unused test directory.' }
[void][IO.Directory]::CreateDirectory($Scratch)
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$script:passed = 0
function Check($Value, [string]$Name) { if (!$Value) { throw "Failed: $Name`n$($script:said -join "`n")" }; $script:passed++; Write-Output "PASS $Name" }

# Before anything can run: no test may reach the real folders.
$env:LOD_HD_TEST_DESKTOP = Join-Path $Scratch 'unused Desktop'
$env:LOD_HD_TEST_STARTMENU = Join-Path $Scratch 'unused Programs'
Remove-Item Env:\LOD_HD_UNATTENDED -ErrorAction SilentlyContinue

# ---- The shipped functions, put together as the builder does ----
function Read-Part([string]$Name) { [IO.File]::ReadAllText((Join-Path $release $Name), $utf8) }
$settingsText = Read-Part 'update-settings.json'
$textsText = Read-Part 'update-text.json'
function Get-Functions([string]$Source) {
  $tokens = $errors = $null
  $tree = [Management.Automation.Language.Parser]::ParseInput($Source, [ref]$tokens, [ref]$errors)
  if ($errors.Count) { throw $errors[0] }
  return @($tree.FindAll({ param($n) $n -is [Management.Automation.Language.FunctionDefinitionAst] }, $false) | ForEach-Object { $_.Extent.Text })
}
. ([scriptblock]::Create((Read-Part 'Player-Release.ps1.in').Replace('@UPDATE_SETTINGS@', $settingsText)))
. ([scriptblock]::Create((Read-Part 'Player-Update.ps1.in').Replace('@UPDATE_TEXTS@', $textsText)))
. ([scriptblock]::Create((Read-Part 'Player-UpdateWindow.ps1.in')))
$manager = (Read-Part 'Release-Manager.ps1.in')
$main = Read-Part 'Player-Manager-Main.ps1.in'
$wanted = @(Get-Functions $manager | Where-Object { $_ -cmatch '^function Write-Atomic\b' }) +
  @(Get-Functions (Read-Part 'Player-Upgrade.ps1.in') | Where-Object { $_ -cmatch '^function Remove-EmptyDirectory\b' }) +
  @(Get-Functions $main)
foreach ($source in $wanted) { . ([scriptblock]::Create($source)) }
$shortcutLimit = 300

# ---- Stand-ins: who is there, what they type, what they see ----
$script:someone = $true
$script:answers = [Collections.Generic.Queue[string]]::new()
$script:asked = @()
$script:said = @()
$script:opened = @()
function Test-UpdateReader { $script:someone -and $env:LOD_HD_UNATTENDED -ne '1' }
function Read-Host([string]$Prompt) {
  $script:asked += $Prompt
  if (!$script:answers.Count) { throw "Unexpected question: $Prompt" }
  return $script:answers.Dequeue()
}
function Write-Host([string]$Object) { $script:said += $Object }
function Open-PlayerFolder([string]$Root) { $script:opened += $Root }

# Names outside the system code page, built from code points so that this file's own encoding does not matter.
$uni = "$([char]0x65E5)$([char]0x672C) Sp$([char]0x00E4)ter $([char]0x0416)"
$names = @{ playHD='LOD HD Player - Play HD'; playNative='LOD HD Player - Play Native'; backgrounds='LOD HD Player - HD Backgrounds' }
$allNames = @($names.backgrounds, $names.playHD, $names.playNative) | ForEach-Object { "$_.lnk" } | Sort-Object

function New-Case([string]$Name, [string]$RootName = 'LOD HD Player') {
  $base = Join-Path $Scratch $Name
  $case = @{ Base=$base; Root=Join-Path $base $RootName; Desktop=Join-Path $base "OneDrive - $uni\Desktop"; Programs=Join-Path $base "Start $uni\Programs" }
  $case.Control = Join-Path $case.Root '.hd-control'
  $case.Menu = Join-Path $case.Programs 'LOD HD Player'
  foreach ($folder in $case.Control, $case.Desktop, $case.Programs) { [void][IO.Directory]::CreateDirectory($folder) }
  foreach ($command in 'Play HD.cmd', 'Play Native.cmd', 'HD Backgrounds.cmd') { [IO.File]::WriteAllText((Join-Path $case.Root $command), '@exit /b 0') }
  $env:LOD_HD_TEST_DESKTOP = $case.Desktop
  $env:LOD_HD_TEST_STARTMENU = $case.Programs
  $script:answers.Clear(); $script:asked = @(); $script:said = @(); $script:opened = @(); $script:someone = $true
  return $case
}
function Answer([string]$Text) { $script:answers.Enqueue($Text) }
function Offer($Case, [string]$Requested = '', $Window = $null) { Invoke-ShortcutOffer $Case.Root $Case.Control $Requested $Window }
function Links([string]$Folder) { if ([IO.Directory]::Exists($Folder)) { @([IO.Directory]::GetFiles($Folder, '*.lnk') | ForEach-Object { [IO.Path]::GetFileName($_) } | Sort-Object) } else { @() } }
function Same($Left, $Right) { (@($Left) -join '|') -ceq (@($Right) -join '|') }
function Record($Case) { Read-ShortcutRecord $Case.Control }
function Target([string]$Path) { [LodPlayerShortcut]::ReadShortcut($Path) }
# Read with the shortcut interface, because the older scripting object cannot open these names.
Initialize-ShortcutNative
function Hash([string]$Path) { (Get-FileHash -LiteralPath $Path).Hash }

# ---- The question ----
$c = New-Case 'enter'
Answer ''
Offer $c
Check ($script:asked.Count -eq 1 -and $script:asked[0] -match 'Desktop' -and $script:asked[0] -match 'Start menu' -and $script:asked[0] -match 'Enter for no') 'one question, which says that Enter means no'
Check ((Record $c) -ceq 'no' -and !(Links $c.Desktop).Count -and !(Test-Path -LiteralPath $c.Menu)) 'Enter creates nothing and records no'
Offer $c
Check ($script:asked.Count -eq 1) 'after No it never asks again'

$c = New-Case 'desktop' "Custom $uni folder"
Answer 'd'
Offer $c
Check ((Same (Links $c.Desktop) $allNames) -and !(Test-Path -LiteralPath $c.Menu) -and (Record $c) -ceq 'desktop') 'D: three loose icons on the Desktop only, with non-English folder names'
Check ((Target (Join-Path $c.Desktop "$($names.playHD).lnk")) -ceq (Join-Path $c.Root 'Play HD.cmd') -and
  (Target (Join-Path $c.Desktop "$($names.playNative).lnk")) -ceq (Join-Path $c.Root 'Play Native.cmd') -and
  (Target (Join-Path $c.Desktop "$($names.backgrounds).lnk")) -ceq (Join-Path $c.Root 'HD Backgrounds.cmd')) 'each shortcut starts its own file of this install'
Offer $c
Check ($script:asked.Count -eq 1) 'asked once after Yes too'

$c = New-Case 'startmenu'
Answer 'S'
Offer $c
Check ((Same (Links $c.Menu) $allNames) -and !(Links $c.Desktop).Count -and (Record $c) -ceq 'startmenu') 'S: one Start menu folder with the three'

$c = New-Case 'both'
Answer 'maybe'
Answer " Both "
Offer $c
Check ($script:asked.Count -eq 2 -and (Same (Links $c.Desktop) $allNames) -and (Same (Links $c.Menu) $allNames) -and (Record $c) -ceq 'both') 'an unclear answer is asked again; Both makes both'

$c = New-Case 'word-no'
Answer 'N'
Offer $c
Check ((Record $c) -ceq 'no' -and !(Links $c.Desktop).Count) 'N means no'

# ---- Nobody there ----
$c = New-Case 'unattended'
$env:LOD_HD_UNATTENDED = '1'
try { Offer $c; Read-OpenFolder $c.Root } finally { Remove-Item Env:\LOD_HD_UNATTENDED }
$script:someone = $false
Offer $c
Read-OpenFolder $c.Root
Check (!$script:asked.Count -and $null -eq (Record $c) -and !(Links $c.Desktop).Count -and !(Test-Path -LiteralPath $c.Menu) -and !$script:opened.Count) 'unattended or redirected: no question, nothing made, nothing recorded, no folder opened'
$env:LOD_HD_UNATTENDED = '1'
try { Offer $c 'Desktop' } finally { Remove-Item Env:\LOD_HD_UNATTENDED }
Check (!$script:asked.Count -and (Same (Links $c.Desktop) $allNames) -and (Record $c) -ceq 'desktop') '-Shortcuts creates without asking, also unattended'
Offer $c 'StartMenu'
Check ((Same (Links $c.Menu) $allNames) -and (Record $c) -ceq 'both') '-Shortcuts adds the other place later and records both'
$c = New-Case 'after-no'
Answer 'n'
Offer $c
Offer $c 'Both'
Check ((Same (Links $c.Desktop) $allNames) -and (Record $c) -ceq 'both') '-Shortcuts works after an earlier no'

# ---- Never over someone else's file ----
$c = New-Case 'foreign'
$foreignLink = Join-Path $c.Desktop "$($names.playHD).lnk"
[LodPlayerShortcut]::WriteShortcut($foreignLink, (Join-Path $env:SystemRoot 'notepad.exe'), $env:SystemRoot, 'mine')
$plain = Join-Path $c.Desktop "$($names.playNative).lnk"
[IO.File]::WriteAllText($plain, 'not a shortcut at all')
$before = @((Hash $foreignLink), (Hash $plain))
Offer $c 'Desktop'
Check ((Hash $foreignLink) -ceq $before[0] -and (Hash $plain) -ceq $before[1]) 'files with our names that are not ours are not overwritten'
Check (@($script:said -match 'not a shortcut of this Player').Count -eq 2 -and (Test-Path -LiteralPath (Join-Path $c.Desktop "$($names.backgrounds).lnk"))) 'each is named in a message and the third is still made'
Update-PlayerShortcuts $c.Root $c.Control
Remove-PlayerShortcuts $c.Root $c.Control
Check ((Hash $foreignLink) -ceq $before[0] -and (Hash $plain) -ceq $before[1] -and (Same (Links $c.Desktop) @((Links $c.Desktop) | Where-Object { $_ -cne "$($names.backgrounds).lnk" }))) 'refresh and uninstall leave them alone'

# ---- Ours by target ----
$c = New-Case 'renamed'
$mine = Join-Path $c.Desktop "My $uni game.lnk"
[LodPlayerShortcut]::WriteShortcut($mine, (Join-Path $c.Root 'Play HD.cmd').ToUpperInvariant(), $c.Root, '')
Offer $c 'Desktop'
Check (!(Test-Path -LiteralPath (Join-Path $c.Desktop "$($names.playHD).lnk")) -and (Links $c.Desktop).Count -eq 3) 'a renamed shortcut of ours counts: no second Play HD'

# ---- Repair and update ----
$c = New-Case 'refresh'
Offer $c 'Both'
$playHd = Join-Path $c.Desktop "$($names.playHD).lnk"
$deleted = Join-Path $c.Desktop "$($names.playNative).lnk"
[IO.File]::Delete($deleted)
[LodPlayerShortcut]::WriteShortcut($playHd, (Join-Path $c.Root 'Play HD.cmd'), $env:SystemRoot, 'changed start folder')
$other = Join-Path $c.Desktop 'Other.lnk'
[LodPlayerShortcut]::WriteShortcut($other, (Join-Path $env:SystemRoot 'notepad.exe'), $env:SystemRoot, '')
$otherHash = Hash $other
$menuHash = Hash (Join-Path $c.Menu "$($names.playHD).lnk")
Update-PlayerShortcuts $c.Root $c.Control
$check = Join-Path $c.Base 'check.lnk'
[IO.File]::Copy($playHd, $check)
$bytes = [IO.File]::ReadAllBytes($check)
Check ([Text.Encoding]::Unicode.GetString($bytes).Contains($c.Root) -or [Text.Encoding]::Unicode.GetString($bytes, 1, $bytes.Length - 1).Contains($c.Root)) 'refresh puts our start folder right'
Check (!(Test-Path -LiteralPath $deleted)) 'refresh does not bring back a deleted shortcut'
Check ((Hash $other) -ceq $otherHash -and (Hash (Join-Path $c.Menu "$($names.playHD).lnk")) -ceq $menuHash) 'refresh rewrites nothing that is already right or not ours'
$c = New-Case 'no-record'
$stale = Join-Path $c.Desktop 'Hand made.lnk'
[LodPlayerShortcut]::WriteShortcut($stale, (Join-Path $c.Root 'Play HD.cmd'), $env:SystemRoot, '')
$staleHash = Hash $stale
Update-PlayerShortcuts $c.Root $c.Control
Remove-PlayerShortcuts $c.Root $c.Control
Check ((Hash $stale) -ceq $staleHash) 'without a record nothing is refreshed or removed'

# ---- Uninstall ----
$c = New-Case 'uninstall'
Offer $c 'Both'
$renamed = Join-Path $c.Desktop "$uni.lnk"
[IO.File]::Move((Join-Path $c.Desktop "$($names.playHD).lnk"), $renamed)
$other = Join-Path $c.Desktop 'Other.lnk'
[LodPlayerShortcut]::WriteShortcut($other, (Join-Path (Join-Path $c.Base 'Another install') 'Play HD.cmd'), $c.Base, '')
[IO.File]::Delete((Join-Path $c.Root 'Play HD.cmd'))
Remove-PlayerShortcuts $c.Root $c.Control
Check ((Same (Links $c.Desktop) @('Other.lnk')) -and !(Test-Path -LiteralPath $c.Menu) -and $null -eq (Record $c)) 'uninstall removes ours, renamed ones too, keeps another install''s, and forgets the answer'
$c = New-Case 'uninstall-kept-folder'
Offer $c 'StartMenu'
$note = Join-Path $c.Menu 'my note.txt'
[IO.File]::WriteAllText($note, 'mine')
Remove-PlayerShortcuts $c.Root $c.Control
Check ((Test-Path -LiteralPath $note) -and !(Links $c.Menu).Count) 'a Start menu folder with other files stays'

# ---- A folder that is missing or can't be written ----
$c = New-Case 'missing'
[IO.Directory]::Delete($c.Desktop)
Answer 'b'
Offer $c
Check ((@($script:said -match 'could not be added to the Desktop').Count -eq 1) -and (Same (Links $c.Menu) $allNames) -and !(Test-Path -LiteralPath $c.Desktop)) 'a missing Desktop gives a message and the Start menu is still made'
$c = New-Case 'readonly'
$security = Get-Acl -LiteralPath $c.Desktop
$deny = [Security.AccessControl.FileSystemAccessRule]::new([Security.Principal.WindowsIdentity]::GetCurrent().User, 'CreateFiles,CreateDirectories', 'Deny')
$security.AddAccessRule($deny)
Set-Acl -LiteralPath $c.Desktop -AclObject $security
try { Offer $c 'Desktop' }
finally {
  [void]$security.RemoveAccessRule($deny)
  Set-Acl -LiteralPath $c.Desktop -AclObject $security
}
Check ((@($script:said -match 'could not be added to the Desktop').Count -eq 1) -and !(Links $c.Desktop).Count) 'a read-only Desktop gives a message and does not fail'

# ---- A record that can't be read ----
$c = New-Case 'broken-record'
[IO.File]::WriteAllText((Join-Path $c.Control 'shortcut.json'), '{broken')
Offer $c
Check (!$script:asked.Count -and !(Links $c.Desktop).Count) 'an unreadable record never asks again'

# ---- The question in the updater's window ----
$c = New-Case 'window'
$script:pages = @()
$script:press = 'startmenu'
function Read-UpdatePage($Page) { $script:pages += $Page; return $script:press }
$mineBefore = $updateWindow
$callers = @{ Files=$null; Process='open'; Next=$null; Page=7; Told=$false; Percent=-1; Step=$null }
Offer $c '' $callers
$page = $script:pages[0]
Check (!$script:asked.Count -and (Same (Links $c.Menu) $allNames) -and (Record $c) -ceq 'startmenu') 'with the updater window open the answer comes from a button'
Check ((Same @($page.buttons | ForEach-Object { $_.id }) @('desktop','startmenu','both','no')) -and $page.close -ceq 'no' -and @($page.buttons | Where-Object { $_.main })[0].id -ceq 'no' -and $page.id -eq 8) 'the page has four buttons, No is the default and closing means No'
Check ([object]::ReferenceEquals($updateWindow, $mineBefore) -and $callers.Page -eq 8) 'the page goes on the updater''s window only'
$c = New-Case 'window-gone'
$script:press = ''
Answer 'd'
Offer $c '' $callers
Check ($script:asked.Count -eq 1 -and (Record $c) -ceq 'desktop') 'a window that is gone asks in the text window'

# ---- Which run asks: Update, not the Play HD message ----
$outer = Join-Path $Scratch 'outer.ps1'
$inner = Join-Path $Scratch 'inner.ps1'
[IO.File]::WriteAllText($inner, "param([string]`$Action)`n" + (Get-Functions $main | Where-Object { $_ -cmatch '^function Test-StartedByUpdate\b' }) + "`nTest-StartedByUpdate")
[IO.File]::WriteAllText($outer, "param([string]`$Action)`nfunction Invoke-Inner { & '$($inner.Replace("'","''"))' -Action Upgrade }`nInvoke-Inner")
Check ((& $outer -Action Update) -eq $true) 'an installer started by Update knows it'
Check ((& $outer -Action PlayHD) -eq $false -and (& $inner -Action Upgrade) -eq $false) 'started by Play HD or by itself it does not ask'

# ---- Open the Player folder ----
$c = New-Case 'open'
Answer ''
Read-OpenFolder $c.Root
Check ((Same $script:opened @($c.Root)) -and $script:asked[0] -match 'Enter for yes') 'Enter opens the Player folder'
Answer 'n'
Read-OpenFolder $c.Root
Check ($script:opened.Count -eq 1) 'N does not open it'
function Open-PlayerFolder([string]$Root) { throw 'no file manager' }
Answer 'y'
Read-OpenFolder $c.Root
Check (@($script:said -match 'could not be opened').Count -eq 1) 'a folder that cannot open gives a message'

# ---- Names, settings and shipped scripts ----
$all = @($updateSettings.shortcutName.playHD.en, $updateSettings.shortcutName.playNative.en, $updateSettings.shortcutName.backgrounds.en)
Check (@($all | Select-Object -Unique).Count -eq 3 -and !@($all + $updateSettings.startFolder.en | Where-Object { $_.IndexOfAny([IO.Path]::GetInvalidFileNameChars()) -ge 0 }).Count) 'the names differ and Windows allows them'
$saved = $updateSettings
$updateSettings = Read-Part 'tests/fixtures/chinese-update-settings.json' | ConvertFrom-Json
$c = New-Case 'other-build'
Offer $c 'Both'
Read-OpenFolder $c.Root
Check (!$script:asked.Count -and !(Links $c.Desktop).Count -and $null -eq (Record $c)) 'a build whose settings name no shortcuts asks nothing here'
$updateSettings = $saved
$shipped = @(Get-ChildItem -LiteralPath $release -File | Where-Object { $_.Name -match '\.(ps1|ps1\.in|cmd)$' })
Check ($shipped.Count -gt 10 -and !@($shipped | Where-Object { [IO.File]::ReadAllText($_.FullName) -match 'WScript\.Shell' }).Count) 'no shipped script uses the older shortcut object'
$parameterCheck = Join-Path $Scratch 'manager.ps1'
[IO.File]::WriteAllText($parameterCheck, $manager, $utf8)
$log = Join-Path $Scratch 'manager.log'
$run = Start-Process -FilePath (Join-Path $PSHOME 'powershell.exe') -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$parameterCheck`" -Action PlayHD -Shortcuts Both" -Wait -PassThru -NoNewWindow -RedirectStandardError $log
Check ($run.ExitCode -ne 0 -and [IO.File]::ReadAllText($log) -match 'Shortcuts works with') '-Shortcuts is refused where it does nothing'
Check (![IO.Directory]::Exists((Join-Path $Scratch 'unused Desktop')) -and ![IO.Directory]::Exists((Join-Path $Scratch 'unused Programs'))) 'nothing was made outside the test folders'
Write-Output "PASS shortcuts ($($script:passed) checks)"
