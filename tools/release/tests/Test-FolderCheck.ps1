#requires -Version 5.1
# The check that keeps the tests out of folders that must not change (Test-Folder.ps1). Everything here is made up: a Java folder, a Severed Chains
# folder, an installed Player, links to them. Each test script is then started with a folder that it has to refuse. Without -Python the Python scripts are left out.
param([Parameter(Mandatory)][string]$Scratch, [string]$Python = '')
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'Test-Folder.ps1')
Assert-TestFolder $Scratch
$Scratch = [IO.Path]::GetFullPath($Scratch)
if (Test-Path -LiteralPath $Scratch) { throw 'Choose an unused test directory.' }
[void][IO.Directory]::CreateDirectory($Scratch)
$before = $env:LOD_PROTECTED_DIRS
$env:LOD_PROTECTED_DIRS = ''
$script:passed = 0
function Pass([string]$Name) { $script:passed++; Write-Output "PASS $Name" }
function Put([string]$Path) { [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($Path)); [IO.File]::WriteAllText($Path,'made up') }
function Get-Snapshot { (Get-ChildItem -LiteralPath $Scratch -Recurse -Force | ForEach-Object { if ($_.PSIsContainer) { $_.FullName } else { "$($_.FullName) $($_.Length) $($_.LastWriteTimeUtc.Ticks)" } } | Sort-Object) -join "`n" }
function Refused([string]$Name, [string]$Why, [string]$Folder, [string[]]$Inputs = @()) {
  $was = Get-Snapshot
  $message = try { Assert-TestFolder $Folder $Inputs; '' } catch { $_.Exception.Message }
  if (!$message.Contains($Why) -or ($Folder -and !$message.Contains($Folder)) -or !$message.Contains('wrong order')) { throw "Failed: $Name. Message: $message" }
  if ((Get-Snapshot) -cne $was) { throw "Failed: $Name changed a file." }
  Pass "refused: $Name"
}
function Allowed([string]$Name, [string]$Folder, [string[]]$Inputs = @()) {
  $was = Get-Snapshot
  Assert-TestFolder $Folder $Inputs
  if ((Get-Snapshot) -cne $was) { throw "Failed: $Name changed a file." }
  Pass "allowed: $Name"
}

try {
  $java = Join-Path $Scratch 'Java Folder'
  $image = Join-Path $Scratch 'java-image'
  $game = Join-Path $Scratch 'Old Game'
  $build = Join-Path $Scratch 'build output'
  Put "$java\bin\java.exe"
  Put "$image\release"; Put "$image\bin\other.txt"
  Put "$game\lod-game-0123.jar"; Put "$game\launch.bat"; Put "$game\saves\one.txt"
  Put "$build\lod-game-0123.jar"
  $player = Join-Path $Scratch 'work\Installed Player'
  Put "$player\.hd-control\identity"; Put "$player\state\saves\one.txt"
  $inJava = 'in a Java installation'; $inGame = 'in a Severed Chains installation'; $inPlayer = 'in an installed Player'; $readOnly = 'only reads'; $protected = 'LOD_PROTECTED_DIRS'

  Allowed 'a new folder' "$Scratch\new\folder"
  Allowed 'a new folder with Java as an input' "$Scratch\new" @($java)
  Allowed 'a name that only starts like an input' "$java 2" @($java)
  Allowed 'a build output with the game file but no game' "$build\test"
  Refused 'no folder' 'No folder' ''
  Refused 'the Java folder' $inJava $java
  Refused 'deep inside the Java folder' $inJava "$java\new\deeper"
  Refused 'a Java folder known by its release file' $inJava "$image\new"
  Refused 'the Severed Chains folder' $inGame $game
  Refused 'inside a folder of the game' $inGame "$game\saves\new"
  Refused 'an installed Player' $inPlayer $player
  Refused 'inside the saves of an installed Player' $inPlayer "$player\state\saves\new"
  Refused 'the control folder of an installed Player' $inPlayer "$player\.hd-control"
  Allowed 'a work folder with an installed Player inside' "$Scratch\work"
  Allowed 'a new folder beside an installed Player' "$Scratch\work\new"
  Refused 'the same folder as an input' $readOnly $build @('', $build)
  Refused 'inside an input' $readOnly "$build\new" @($java, "$build\")
  Refused 'an input that does not exist yet' $readOnly "$Scratch\later\new" @("$Scratch\later")

  Refused 'another case' $inJava "$java\new".ToUpperInvariant()
  Refused 'another case of an input' $readOnly "$build\new".ToUpperInvariant() @($build)
  Refused 'a way back with ..' $inJava "$Scratch\new\..\Java Folder\new"
  Refused 'forward slashes' $inJava "$java\new".Replace('\','/')
  Refused 'a long-path name' $inJava "\\?\$java\new"
  [void](New-Item -ItemType Junction -Path "$Scratch\link" -Target $java)
  Refused 'a link to the Java folder' $inJava "$Scratch\link"
  Refused 'inside a link to the Java folder' $inJava "$Scratch\link\new"
  [void](New-Item -ItemType Junction -Path "$Scratch\deep link" -Target "$game\saves")
  Refused 'a link to a folder of the game' $inGame "$Scratch\deep link\new"
  [void](New-Item -ItemType Junction -Path "$Scratch\player link" -Target "$player\state")
  Refused 'a link to a folder of an installed Player' $inPlayer "$Scratch\player link\new"
  Refused 'an input given as a link' $readOnly "$java\new" @("$Scratch\link")
  Put "$Scratch\gone\x"; [void](New-Item -ItemType Junction -Path "$Scratch\dead link" -Target "$Scratch\gone"); [IO.Directory]::Delete("$Scratch\gone",$true)
  Refused 'a link that leads nowhere' 'could not be checked' "$Scratch\dead link\new"
  $short = (New-Object -ComObject Scripting.FileSystemObject).GetFolder($java).ShortPath
  if ([IO.Path]::GetFileName($short) -ne 'Java Folder') { Refused 'a short name' $inJava "$short\new" }
  else { Write-Output 'SKIP a short name (this drive has none)' }
  Push-Location -LiteralPath $java
  try { Refused 'a name without a path, started in the Java folder' $inJava 'new' } finally { Pop-Location }

  $env:LOD_PROTECTED_DIRS = "$Scratch\none; `"$build`" ;"
  Refused 'a protected folder' $protected "$build\new"
  Allowed 'a new folder beside a protected one' "$Scratch\new"
  $env:LOD_PROTECTED_DIRS = ''

  # Every script: a new folder inside the made-up Java folder, or the options swapped
  $winps = Join-Path $PSHOME 'powershell.exe'
  if (![IO.File]::Exists($winps)) { $winps = 'powershell.exe' }
  function Start-Refused([string]$Name, [string]$Program, [string[]]$Arguments) {
    $was = Get-Snapshot
    $line = ($Arguments | ForEach-Object { '"' + $_ + '"' }) -join ' '
    $start = [Diagnostics.ProcessStartInfo]::new($Program,$line)
    $start.UseShellExecute = $false; $start.CreateNoWindow = $true; $start.RedirectStandardOutput = $start.RedirectStandardError = $start.RedirectStandardInput = $true
    $start.WorkingDirectory = $Scratch
    $child = [Diagnostics.Process]::Start($start)
    try {
      $child.StandardInput.Close()
      $errors = $child.StandardError.ReadToEndAsync(); $out = $child.StandardOutput.ReadToEndAsync()
      if (!$child.WaitForExit(30000)) { throw "Failed: $Name did not stop." }
      $said = ($out.Result + $errors.Result) -replace '\s+',''
      if (!$child.ExitCode -or !$said.Contains("Thetestwon'tusethisfolder") -or !$said.Contains('inaJavainstallation')) { throw "Failed: $Name ended with $($child.ExitCode): $($out.Result) $($errors.Result)" }
    } finally { if (!$child.HasExited) { $child.Kill() }; $child.Dispose() }
    if ((Get-Snapshot) -cne $was) { throw "Failed: $Name wrote something." }
    Pass "refused by $Name"
  }
  $shell = @('-NoProfile','-ExecutionPolicy','Bypass','-File')
  foreach ($file in Get-ChildItem -LiteralPath $PSScriptRoot -Filter 'Test-*.ps1') {
    $given = (Get-Command $file.FullName).Parameters
    $folder = @('Scratch','Fixture' | Where-Object { $given.ContainsKey($_) })
    if (!$folder.Count) { if ($file.Name -ne 'Test-Folder.ps1') { throw "Failed: add the folder option of $($file.Name) to this test." }; continue }
    $options = @("-$($folder[0])","$java\new")
    if ($given.ContainsKey('Python')) { $options += '-Python','python.exe' }
    if ($given.ContainsKey('JavaHome')) { $options += '-JavaHome',"$Scratch\new" }
    if ($given.ContainsKey('Case')) { $options += '-Case','valid' }
    Start-Refused $file.Name $winps ($shell + $file.FullName + $options)
  }
  if ($Python) {
    $calls = [ordered]@{
      'chinese_setup_fixtures.py' = @($java,"$Scratch\new",'new'); 'player_updater_fixtures.py' = @("$java\new"); 'setup_resume_fixtures.py' = @("$java\new")
      'render_chinese_window.py' = @("$java\new"); 'render_updater.py' = @("$java\new"); 'update_server.py' = @("$java\new")
      'test_update_console.py' = @($java,"$Scratch\new"); 'test_update_window.py' = @("$java\new")
    }
    foreach ($name in $calls.Keys) { Start-Refused $name $Python (@('-B',(Join-Path $PSScriptRoot $name)) + $calls[$name]) }
    $window = Join-Path $PSScriptRoot 'test_update_window.py'
    Start-Refused 'test_update_window.py --chinese with the folders swapped' $Python @('-B',$window,'--chinese',"$Scratch\new",$java)
    Start-Refused 'test_update_window.py for its pictures folder' $Python @('-B',$window,"$Scratch\new","$java\new")
    foreach ($file in Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.py') {
      if (!$calls.Contains($file.Name) -and $file.Name -ne 'test_folder.py' -and [IO.File]::ReadAllText($file.FullName) -match 'sys\.argv|argparse') { throw "Failed: add $($file.Name) to this test." }
    }
  } else { Write-Output 'SKIP the Python scripts (no -Python)' }
} finally { $env:LOD_PROTECTED_DIRS = $before }
Write-Output "FOLDER_CHECK=$script:passed passed"
