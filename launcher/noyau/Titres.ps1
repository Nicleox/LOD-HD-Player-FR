# Titres de régions en français : fabrique sur ce PC une copie du module WarpFX du pack avec nos 8 images à la place des titres anglais.

function Expand-Titre([string]$Chemin) {
  $sortie = New-Object IO.MemoryStream
  $entree = New-Object IO.Compression.GZipStream([IO.File]::OpenRead($Chemin), [IO.Compression.CompressionMode]::Decompress)
  try { $entree.CopyTo($sortie) } finally { $entree.Dispose() }
  return , $sortie.ToArray()
}

function Get-EmpreinteOctets([byte[]]$Octets) {
  $sha = [Security.Cryptography.SHA256]::Create()
  try { return [BitConverter]::ToString($sha.ComputeHash($Octets)).Replace('-', '').ToLowerInvariant() } finally { $sha.Dispose() }
}

function Get-OctetsCrc([string]$Hexa) { return , [BitConverter]::GetBytes([Convert]::ToUInt32($Hexa, 16)) }

# Ne fait rien si le module est déjà bon. Les entrées de l'original ne sont pas compressées : seuls les pixels des 8 titres et leurs sommes
# de contrôle changent, sur place. Le résultat est donc identique partout, et pack4k.json connaît son empreinte.
function New-ModuleTitres($Chemins, $Catalogue) {
  $t = $Catalogue.titres
  $final = Join-Sur $Chemins.Pack4k $t.chemin
  if ((Get-Longueur $final) -eq $t.octets -and (Get-Empreinte $final) -ceq $t.sha256) { return }

  $origine = Join-Sur $Chemins.Pack4k $t.source
  $attendu = @($Catalogue.fichiers | Where-Object { $_.chemin -ceq $t.source })[0]
  if ((Get-Longueur $origine) -ne $attendu.octets -or (Get-Empreinte $origine) -cne $attendu.sha256) { Stop-Tache 'titres' 'Le module des titres du pack 4K manque ou est abîmé.' 'Lance « Vérifier » pour réparer le pack 4K.' }
  $source = Open-SourceFichier $origine
  try {
    $lecteur = New-Lecteur $source
    $entrees = @{}
    foreach ($e in @(Read-Centrale $lecteur $Chemins.Pack4k)) { $entrees[$e.Nom] = $e }
    Set-Lecteur $lecteur 0 $source.Taille
    $module = Read-Exact $lecteur ([int]$source.Taille)
    $dossier = [IO.Path]::Combine($Chemins.Launcher, 'titres')
    foreach ($titre in (Read-Json ([IO.Path]::Combine($dossier, 'titres.json'))).titres) {
      $image = Expand-Titre (Join-Sur $dossier $titre.fichier)
      $e = $entrees[$titre.entree]
      if (!$e -or $e.Methode -ne 0 -or $e.Octets -ne $image.Length -or (Get-EmpreinteOctets $image) -cne $titre.sha256) { Stop-Tache 'titres' "Le titre $($titre.fichier) ne va pas dans ce module." }
      Set-Lecteur $lecteur $e.Debut $e.Limite
      $crc = Get-OctetsCrc $titre.crc32
      [Array]::Copy($image, 0, $module, (Read-EnTete $lecteur $e), $image.Length)
      [Array]::Copy($crc, 0, $module, $e.Debut + 14, 4)
      [Array]::Copy($crc, 0, $module, $e.Fiche + 16, 4)
    }
  } finally { Close-Source $source }
  if ((Get-EmpreinteOctets $module) -cne $t.sha256) { Stop-Tache 'titres' 'Le module des titres en français n''est pas celui attendu.' 'Télécharge à nouveau le launcher.' }
  Write-Atomique $final $module
}
