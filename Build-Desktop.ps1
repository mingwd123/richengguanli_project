$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$desktop = Join-Path $PSScriptRoot 'src/desktop'
$version = (Get-Content "$desktop/package.json" -Raw | ConvertFrom-Json).version
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Invalid desktop version' }
$config = Get-Content "$desktop/src-tauri/tauri.conf.json" -Raw -Encoding utf8 | ConvertFrom-Json
if ($config.version -ne $version) { throw 'Version mismatch in tauri.conf.json' }
$target = Join-Path $desktop 'src-tauri/target'
$cache = Join-Path $desktop 'src-tauri/target-nov14'
if (Test-Path "$cache/release/deps") { $target = $cache }
$env:CARGO_TARGET_DIR = $target
Set-Location -LiteralPath $desktop
if (!(Test-Path 'node_modules/.bin/tauri.cmd')) { throw 'Run npm ci in src/desktop first.' }
npm.cmd test
if ($LASTEXITCODE) { throw 'Tests failed' }
npm.cmd run tauri:build -- --bundles nsis
if ($LASTEXITCODE) { throw 'Desktop build failed' }
$binary = Get-Item "$target/release/dayliane-desktop.exe"
$setup = Get-Item "$target/release/bundle/nsis/Dayliane_${version}_x64-setup.exe"
foreach ($file in @($binary,$setup)) {
  if ($file.VersionInfo.ProductVersion -ne $version -or $file.Length -lt 1MB) { throw 'Version or size check failed' }
}
$dest = Join-Path $PSScriptRoot "releases/desktop/$version"
if (Test-Path $dest) { $dest = Join-Path $dest (Get-Date -Format 'yyyyMMdd-HHmmss') }
New-Item -ItemType Directory -Path $dest | Out-Null
Copy-Item -LiteralPath $binary.FullName -Destination "$dest/Dayliane-timeline.exe"
Copy-Item -LiteralPath $setup.FullName -Destination $dest
$root = Join-Path $PSScriptRoot 'Dayliane-timeline.exe'
$stage = Join-Path $dest 'new.tmp'
Copy-Item -LiteralPath "$dest/Dayliane-timeline.exe" -Destination $stage
if ((Get-FileHash $stage).Hash -ne (Get-FileHash $binary.FullName).Hash -or
    (Get-FileHash "$dest/$($setup.Name)").Hash -ne (Get-FileHash $setup.FullName).Hash) {throw 'Copy verification failed'}
Write-Host "Verified $version in $dest"
if (Test-Path -LiteralPath $root) {
  $previous = (Get-Item -LiteralPath $root).VersionInfo.ProductVersion
  $backup = Join-Path $dest "Dayliane-timeline-$previous-backup.exe"
  try { [IO.File]::Replace($stage,$root,$backup) }
  catch {
    if (!(Test-Path -LiteralPath $root) -or !(Test-Path -LiteralPath $stage)) {throw}
    # A running Windows executable may allow renaming but refuse replacement.
    Move-Item -LiteralPath $root -Destination $backup
    try { Move-Item -LiteralPath $stage -Destination $root }
    catch { Move-Item -LiteralPath $backup -Destination $root; throw }
  }
} else { Move-Item -LiteralPath $stage -Destination $root }
Write-Host "Updated $root. Exit any previous instance from the tray before launching."
