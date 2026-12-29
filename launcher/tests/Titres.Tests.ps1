. ([IO.Path]::Combine($PSScriptRoot, 'Aides-Pack.ps1'))
function New-RacineTitres([string]$Dossier) {
  $c = Get-Chemins $Dossier; $p = New-FauxPack $c; $f = Join-Sur $c.Pack4k 'mods/Warp.jar'
  New-Dossier ([IO.Path]::GetDirectoryName($f)); [IO.File]::WriteAllBytes($f, $p.Contenus['mods/Warp.jar'])
  return @{ C = $c; P = $p; Origine = $f; Final = (Join-Sur $c.Pack4k 'mods/Warp-FR.jar'); K = (Read-Catalogue4K $c) }
}
Test 'Titres : seules nos images changent dans le module' {
  param($d)
  $r = New-RacineTitres $d; New-ModuleTitres $r.C $r.K
  Egal (Get-ShaOctets $r.P.Francais) (Get-Empreinte $r.Final); Egal (Get-ShaOctets $r.P.Contenus['mods/Warp.jar']) (Get-Empreinte $r.Origine) 'l''original ne bouge pas'
  # Relu par .NET, qui contrôle les sommes sous PowerShell 7.
  $z = [IO.Compression.ZipFile]::OpenRead($r.Final)
  try { Egal @('a.class', 't/name0.rgba', 't/name1.rgba', 'b.txt') @($z.Entries | ForEach-Object FullName); foreach ($e in $z.Entries) { $m = New-Object IO.MemoryStream; $s = $e.Open(); $s.CopyTo($m); $s.Dispose(); Egal $e.Length $m.Length } } finally { $z.Dispose() }
}
Test 'Titres : refait s''il manque ou s''il a été modifié, gardé sinon' {
  param($d)
  $r = New-RacineTitres $d; New-ModuleTitres $r.C $r.K
  $t = [DateTime]::UtcNow.AddDays(-3); [IO.File]::SetLastWriteTimeUtc($r.Final, $t); New-ModuleTitres $r.C $r.K; Vrai ([Math]::Abs(([IO.File]::GetLastWriteTimeUtc($r.Final) - $t).TotalSeconds) -lt 3) 'gardé'
  $o = [IO.File]::ReadAllBytes($r.Final); $o[60] = $o[60] -bxor 1; [IO.File]::WriteAllBytes($r.Final, $o); New-ModuleTitres $r.C $r.K; Egal (Get-ShaOctets $r.P.Francais) (Get-Empreinte $r.Final)
}
Test 'Titres : un module d''origine ou un titre inattendu n''est jamais utilisé' {
  param($d)
  $r = New-RacineTitres $d
  $f = [IO.Path]::Combine($r.C.Launcher, 'titres', 'titres.json'); $bon = Read-Json $f; $j = Read-Json $f; $j.titres[0].sha256 = 'b' * 64; Write-Json $f $j; Refuse 'titres' { New-ModuleTitres $r.C $r.K }
  Write-Json $f @{ schema = 1; titres = @($bon.titres[0]) }; Refuse 'titres' { New-ModuleTitres $r.C $r.K }
  Write-Json $f $bon; $o = [IO.File]::ReadAllBytes($r.Origine); $o[60] = $o[60] -bxor 1; [IO.File]::WriteAllBytes($r.Origine, $o); Refuse 'titres' { New-ModuleTitres $r.C $r.K }
  [IO.File]::Delete($r.Origine); Refuse 'titres' { New-ModuleTitres $r.C $r.K }; Vrai (![IO.File]::Exists($r.Final)) 'rien posé'
}
Test 'Titres livrés : 8 images de 1024 sur 192, conformes à titres.json' {
  param($d)
  $dossier = [IO.Path]::Combine([IO.Path]::GetDirectoryName($PSScriptRoot), 'titres'); $l = @((Read-Json ([IO.Path]::Combine($dossier, 'titres.json'))).titres); Egal 8 $l.Count
  for ($i = 0; $i -lt 8; $i++) {
    Egal "seraphim/warp/name$i.rgba" $l[$i].entree; $o = Expand-Titre (Join-Sur $dossier $l[$i].fichier)
    Egal 786436 $o.Length; Egal @(4, 0, 0, 192) @($o[0..3] | ForEach-Object { [int]$_ }); Egal $l[$i].sha256 (Get-EmpreinteOctets $o); Egal $l[$i].crc32 ('{0:x8}' -f (Get-Comprime $o).Crc)
  }
}
