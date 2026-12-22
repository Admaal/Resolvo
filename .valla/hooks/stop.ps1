# stop: gauntlet si hay cambios sin commitear o un commit que aun no lo ha pasado.
# Sin nada pendiente, o aborted, sale al momento.
$ErrorActionPreference = "Continue"
$utf8 = New-Object System.Text.UTF8Encoding $false
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8

function Write-Empty {
  [Console]::Out.WriteLine("{}")
}

$timings = Join-Path $PSScriptRoot "gate-timings.log"

# Contenido del arbol de trabajo como hash de git, sin tocar el indice.
function Get-WorkTreeHash {
  $temp = Join-Path ([System.IO.Path]::GetTempPath()) ("valla-stop-" + [guid]::NewGuid().ToString("n"))
  try {
    $index = [string](& git rev-parse --git-path index 2>$null)
    if ($index -and (Test-Path -LiteralPath $index)) { Copy-Item -LiteralPath $index -Destination $temp }
    $env:GIT_INDEX_FILE = $temp
    & git add -A 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) { return "" }
    return ([string](& git write-tree 2>$null)).Trim()
  } catch {
    return ""
  } finally {
    Remove-Item Env:GIT_INDEX_FILE -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $temp -ErrorAction SilentlyContinue
  }
}

# Con el arbol limpio queda trabajo pendiente si HEAD no esta en la base y no hay un full
# en verde, ni de ese commit ni del mismo contenido antes de commitearlo. Asi commitear
# no se salta el gauntlet, y tampoco lo repite.
function Test-UnverifiedCommit {
  $sha = [string](& git rev-parse --verify --quiet HEAD 2>$null)
  if ($LASTEXITCODE -ne 0 -or -not $sha) { return $false }
  foreach ($base in @("origin/main", "origin/master")) {
    & git rev-parse --verify --quiet $base 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) { continue }
    & git merge-base --is-ancestor HEAD $base 2>$null
    if ($LASTEXITCODE -eq 0) { return $false }
    break
  }
  if (-not (Test-Path $timings)) { return $true }
  $tree = ([string](& git rev-parse "HEAD^{tree}" 2>$null)).Trim()
  $pattern = '^\S+ ((full|ci) ' + [regex]::Escape($sha.Trim()) + '|tree ' + [regex]::Escape($tree) + ') RESULT 0 ms exit='
  $last = @(Get-Content -Path $timings -Encoding utf8 -ErrorAction SilentlyContinue | Where-Object { $_ -match $pattern }) | Select-Object -Last 1
  return -not ($last -and ([string]$last).EndsWith("exit=0"))
}

$inputJson = [Console]::In.ReadToEnd()
if ($inputJson -and $inputJson.Length -gt 0 -and $inputJson[0] -eq [char]0xFEFF) {
  $inputJson = $inputJson.Substring(1)
}

$status = "completed"
try {
  if ($inputJson) {
    $payload = $inputJson | ConvertFrom-Json
    if ($payload.PSObject.Properties.Name -contains "status" -and $payload.status) {
      $status = [string]$payload.status
    }
  }
} catch {
  $status = "completed"
}

if ($status -eq "aborted") {
  Write-Empty
  exit 0
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $repoRoot

$porcelain = & git status --porcelain 2>$null
if ($LASTEXITCODE -ne 0 -or (-not $porcelain -and -not (Test-UnverifiedCommit))) {
  Write-Empty
  exit 0
}

$lockPath = Join-Path $PSScriptRoot "gauntlet.lock"
$lockStream = $null
try {
  $lockStream = [System.IO.File]::Open(
    $lockPath,
    [System.IO.FileMode]::OpenOrCreate,
    [System.IO.FileAccess]::Write,
    [System.IO.FileShare]::None
  )
} catch {
  [Console]::Error.WriteLine("Gauntlet ya en curso; se omite este stop.")
  Write-Empty
  exit 0
}

try {
  $gates = Join-Path (Join-Path $repoRoot "scripts") "gates.ps1"
  $tree = Get-WorkTreeHash
  $out = & $gates full 2>&1 | Out-String
  $code = $LASTEXITCODE
  if ($code -ne 0 -or $out -match '(?m)^FALLO ') {
    $text = $out.Trim()
    if ($text.Length -gt 8000) {
      $text = $text.Substring($text.Length - 8000)
    }
    $msg = "La gauntlet ha fallado. Corrige antes de dar la tarea por cerrada.`n$text"
    $json = @{ followup_message = $msg } | ConvertTo-Json -Compress
    [Console]::Out.WriteLine($json)
  } else {
    if ($tree) {
      $stamp = Get-Date -Format "yyyy-MM-ddTHH:mm:ss"
      Add-Content -Path $timings -Value "$stamp tree $tree RESULT 0 ms exit=0" -Encoding utf8 -ErrorAction SilentlyContinue
    }
    Write-Empty
  }
} finally {
  if ($lockStream) {
    $lockStream.Close()
    $lockStream.Dispose()
  }
}
exit 0
