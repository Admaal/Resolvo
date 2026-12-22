# Motor de la valla: lo sustituye el comando de actualizacion del kit.
# Los comandos del proyecto viven en scripts/gates.config.ps1 y este fichero no
# los toca. `full` (lo llama stop) corre la mutacion incremental; `ci`, la completa.
param(
  [Parameter(Mandatory = $true, Position = 0)]
  [string]$Mode,
  # fast acepta varias rutas: gates.ps1 fast a.ts b.ts ...
  [Parameter(Position = 1, ValueFromRemainingArguments = $true)]
  [string[]]$Route = @()
)

$ErrorActionPreference = "Continue"
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding $false

$configPath = Join-Path $PSScriptRoot "gates.config.ps1"
if (-not (Test-Path $configPath)) {
  Write-Output "FALLO falta scripts/gates.config.ps1: los comandos de la valla viven ahi"
  exit 1
}
. $configPath
if (-not (Get-Variable -Name MutationInFull -ErrorAction SilentlyContinue)) { $MutationInFull = $true }
if (-not (Get-Variable -Name RedExemptPatterns -ErrorAction SilentlyContinue)) { $RedExemptPatterns = @() }
# Una comprobacion en los stacks habituales (JS, JVM, Python, Dart, Go, PHP, C#, Rust).
if (-not (Get-Variable -Name AssertPattern -ErrorAction SilentlyContinue)) {
  $AssertPattern = '\b(XCT)?[aA]ssert\w*\s*[(.<{!]|^\s*assert\w*\s|[eE]xpect\w*\s*[(.<{]|\bverify\w*\s*[(.{]|\bshould(Be|Not|Have|Throw|Equal|Contain|Match)|\.[sS]hould\b|\bShould\s+-|\brequire\.[A-Z]|\bt\.(Error|Fatal|Fail|is|true|false|deepEqual|equal|same|throws)\w*\s*\(|\bfail\w*\s*\(|@ArchTest'
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location $repoRoot
$timingLog = Join-Path (Join-Path (Join-Path $repoRoot ".valla") "hooks") "gate-timings.log"
$timingDir = Split-Path $timingLog
if (-not (Test-Path $timingDir)) {
  New-Item -ItemType Directory -Path $timingDir -Force | Out-Null
}

# $IsWindows no existe en Windows PowerShell 5.1 (Desktop): alli siempre es Windows.
$script:onWindows = ($PSVersionTable.PSEdition -eq "Desktop") -or [bool]$IsWindows

$script:headSha = "no-sha"
$parsedSha = & git rev-parse HEAD 2>$null
if ($LASTEXITCODE -eq 0 -and $parsedSha) {
  $script:headSha = ([string]$parsedSha).Trim()
}

if ($Mode -ne "fast" -and $Mode -ne "full" -and $Mode -ne "ci" -and $Mode -ne "verify") {
  Write-Output "Uso: gates.ps1 fast [ruta] | full | ci | verify"
  exit 1
}

$script:failed = $false
$script:todoLeft = $false
$log = New-Object System.Collections.Generic.List[string]

function Test-Todo([string]$command) {
  return [string]::IsNullOrWhiteSpace($command) -or $command -match '(?i)\bTODO[-A-Z0-9]*'
}

function Test-HasTodoMarker([string]$value) {
  return (-not [string]::IsNullOrWhiteSpace($value)) -and ($value -match '(?i)\bTODO[-A-Z0-9]*')
}

function Test-IsTestFile([string]$relative) {
  return $relative -match $TestFilePattern
}

# -Expected: un fallo es el resultado buscado (la repeticion del RED); no marca el gate.
function Invoke-Gate([string]$name, [string]$command, [switch]$Expected) {
  if (Test-Todo $command) {
    $script:todoLeft = $true
    $log.Add("OMITIDO ${name}: marcador sin rellenar ($command)")
    return $null
  }

  $sw = [Diagnostics.Stopwatch]::StartNew()
  $outFile = [System.IO.Path]::GetTempFileName()
  $utf8 = New-Object System.Text.UTF8Encoding $false
  if ($script:onWindows) {
    $cmdFile = [System.IO.Path]::ChangeExtension($outFile, ".cmd")
    # La consola nueva abre con la pagina de codigos del sistema y el .cmd va en UTF-8.
    [System.IO.File]::WriteAllText($cmdFile, "@echo off`r`nchcp 65001 >nul`r`n$command`r`n", $utf8)
    # ShellExecute no hereda la salida de este proceso. Con `& cmd`, un daemon que arranque el
    # comando (Gradle) se la queda abierta y el hook no termina hasta que el daemon muere.
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = "cmd.exe"
    $psi.Arguments = "/d /s /c `"`"$cmdFile`" > `"$outFile`" 2>&1`""
    $psi.WorkingDirectory = $repoRoot
    $psi.UseShellExecute = $true
    $psi.WindowStyle = [System.Diagnostics.ProcessWindowStyle]::Hidden
    $proc = [System.Diagnostics.Process]::Start($psi)
    $proc.WaitForExit()
    $code = $proc.ExitCode
  } else {
    $cmdFile = [System.IO.Path]::ChangeExtension($outFile, ".sh")
    [System.IO.File]::WriteAllText($cmdFile, "$command`n", $utf8)
    & bash $cmdFile > $outFile 2>&1
    $code = $LASTEXITCODE
  }
  if ($null -eq $code) { $code = 1 }
  $sw.Stop()
  $ms = $sw.ElapsedMilliseconds
  $log.Add("<< ${name}: $ms ms (exit $code)")
  $stamp = Get-Date -Format "yyyy-MM-ddTHH:mm:ss"
  Add-Content -Path $timingLog -Value "$stamp $Mode $script:headSha $name $ms ms exit=$code" -Encoding utf8 -ErrorAction SilentlyContinue
  if ($code -ne 0 -and -not $Expected) {
    $script:failed = $true
    $tail = @(Get-Content -Path $outFile -Tail 80 -ErrorAction SilentlyContinue)
    foreach ($line in $tail) { $log.Add([string]$line) }
    $log.Add("FALLO $name (exit $code)")
  }
  Remove-Item $outFile -ErrorAction SilentlyContinue
  Remove-Item $cmdFile -ErrorAction SilentlyContinue
  return $code
}

function Add-GitNames([System.Collections.Generic.List[string]]$names, [string[]]$items) {
  foreach ($n in @($items)) {
    if ($n) { $names.Add([string]$n) }
  }
}

function Test-GitRef([string]$ref) {
  & git rev-parse --verify --quiet $ref 2>$null | Out-Null
  return $LASTEXITCODE -eq 0
}

function Get-DiffNames([string]$range) {
  $out = @(& git diff --name-only $range 2>$null)
  if ($LASTEXITCODE -ne 0) { return @() }
  return @($out | Where-Object { $_ })
}

function Get-ChangedFiles {
  $names = New-Object System.Collections.Generic.List[string]
  Add-GitNames $names @(& git diff --name-only 2>$null)
  Add-GitNames $names @(& git diff --name-only --cached 2>$null)
  Add-GitNames $names @(& git ls-files --others --exclude-standard 2>$null)

  $base = $null
  if (Test-GitRef "origin/main") { $base = "origin/main" }
  elseif (Test-GitRef "origin/master") { $base = "origin/master" }
  if ($base) {
    Add-GitNames $names (Get-DiffNames "$base...HEAD")
  } elseif ($env:GITHUB_BASE_SHA) {
    Add-GitNames $names (Get-DiffNames "$($env:GITHUB_BASE_SHA)...HEAD")
  }

  if ($names.Count -eq 0 -and $env:GITHUB_ACTIONS -eq "true") {
    Add-GitNames $names (Get-DiffNames "HEAD~1...HEAD")
  }
  return @($names)
}

function Get-ChangedDomainFiles {
  $found = New-Object System.Collections.Generic.List[string]
  foreach ($n in (Get-ChangedFiles)) {
    if (-not $n) { continue }
    $norm = ([string]$n).Replace("\", "/")
    foreach ($p in $DomainPaths) {
      $prefix = ([string]$p).Replace("\", "/")
      if ($prefix -and -not (Test-Todo $prefix) -and $norm.StartsWith($prefix)) {
        if (-not $found.Contains($norm)) { $found.Add($norm) }
        break
      }
    }
  }
  return @($found)
}

function Get-StrykerRelative([string]$path) {
  $norm = $path.Replace("\", "/")
  $root = ([string]$MutationRoot).Replace("\", "/")
  if ($root -and -not $root.EndsWith("/")) { $root = "$root/" }
  if ($root -and $norm.StartsWith($root)) {
    return $norm.Substring($root.Length)
  }
  return $norm
}

function Get-MutationInvocation([string]$gateMode, [string[]]$domainFiles) {
  if ($gateMode -eq "ci") {
    return $MutationCommand
  }
  if ($MutationTool -eq "pit") {
    $arg = ([string]$PitIncrementalArg).Trim()
    if ($arg) { return "$MutationCommand $arg" }
    return $MutationCommand
  }
  $prod = New-Object System.Collections.Generic.List[string]
  foreach ($file in @($domainFiles)) {
    if (-not $file) { continue }
    # Un fichero borrado no se puede mutar.
    if (-not (Test-Path -LiteralPath (Join-Path $repoRoot $file))) { continue }
    $rel = Get-StrykerRelative $file
    if ($rel -match '(?i)\.(test|spec)\.(ts|tsx|js|jsx)$') { continue }
    if ($rel -match '(^|/)__tests__/') { continue }
    if (-not $prod.Contains($rel)) { $prod.Add($rel) }
  }
  # npx pasa los flags directamente a Stryker; npm run necesita `--`.
  $sep = " --"
  if ($MutationCommand -match '^\s*npx\b') { $sep = "" }
  if ($prod.Count -eq 0) {
    return "$MutationCommand$sep --incremental"
  }
  $list = ($prod -join ",")
  return "$MutationCommand$sep --incremental --mutate `"$list`""
}

function Write-GateResult {
  $resultExit = 0
  if ($script:failed) { $resultExit = 1 }
  $stamp = Get-Date -Format "yyyy-MM-ddTHH:mm:ss"
  Add-Content -Path $timingLog -Value "$stamp $Mode $script:headSha RESULT 0 ms exit=$resultExit" -Encoding utf8 -ErrorAction SilentlyContinue
}

# -Replay: solo las pasadas de test, con nombre replay-*, sin lint y sin marcar el
# gate si fallan. Devuelve si alguna pasada fallo.
function Invoke-Fast([string[]]$routeArgs, [switch]$Replay) {
  $anyFailed = $false
  $prefixName = if ($Replay) { "replay-" } else { "" }
  if (-not $Replay) { Invoke-Gate "lint" $LintCommand | Out-Null }
  # Una pasada por cada prefijo de $FastRoutes que toque alguna ruta, en el orden
  # de $FastRoutes. La suite por defecto solo si alguna ruta no encaja (o no hay rutas).
  $routes = @($routeArgs | Where-Object { $_ } | ForEach-Object { ([string]$_).Replace("\", "/").TrimStart("/") })
  $matched = New-Object System.Collections.Generic.List[int]
  $needDefault = $routes.Count -eq 0
  foreach ($relative in $routes) {
    $hit = $false
    for ($k = 0; $k -lt $FastRoutes.Count; $k++) {
      $prefix = [string]$FastRoutes[$k].Prefix
      if (-not (Test-Todo $prefix) -and $relative.StartsWith($prefix)) {
        if (-not $matched.Contains($k)) { $matched.Add($k) }
        $hit = $true
        break
      }
    }
    if (-not $hit) { $needDefault = $true }
  }
  for ($k = 0; $k -lt $FastRoutes.Count; $k++) {
    if ($matched.Contains($k)) {
      $prefix = [string]$FastRoutes[$k].Prefix
      $code = Invoke-Gate "${prefixName}test[$prefix]" ([string]$FastRoutes[$k].Command) -Expected:$Replay
      if ($null -ne $code -and $code -ne 0) { $anyFailed = $true }
    }
  }
  if ($needDefault) {
    $code = Invoke-Gate "${prefixName}test" $FastTestCommand -Expected:$Replay
    if ($null -ne $code -and $code -ne 0) { $anyFailed = $true }
  }
  return $anyFailed
}

# --- verify: las comprobaciones mecanicas que antes hacia el verificador ---------

function Get-BaseRef {
  if (Test-GitRef "origin/main") { return "origin/main" }
  if (Test-GitRef "origin/master") { return "origin/master" }
  if ($env:GITHUB_BASE_SHA -and (Test-GitRef $env:GITHUB_BASE_SHA)) { return $env:GITHUB_BASE_SHA }
  return $null
}

# Nombres de los comandos obligatorios de gates.config.ps1 que siguen en TODO.
function Get-TodoNames {
  $names = @()
  if (Test-Todo $LintCommand) { $names += "LintCommand" }
  if (Test-Todo $FastTestCommand) { $names += "FastTestCommand" }
  foreach ($r in @($FastRoutes)) {
    if ((Test-Todo ([string]$r.Prefix)) -or (Test-Todo ([string]$r.Command))) { $names += "FastRoutes"; break }
  }
  foreach ($c in @($FullCommands)) { if (Test-Todo ([string]$c)) { $names += "FullCommands"; break } }
  $tool = ([string]$MutationTool).Trim().ToLowerInvariant()
  if (Test-Todo $tool) {
    $names += "MutationTool"
  } elseif ($tool -ne "none") {
    if (Test-Todo $MutationCommand) { $names += "MutationCommand" }
    foreach ($d in @($DomainPaths)) { if (Test-Todo ([string]$d)) { $names += "DomainPaths"; break } }
    if (($tool -eq "stryker") -and (Test-Todo ([string]$MutationRoot))) { $names += "MutationRoot" }
    if (($tool -eq "pit") -and (Test-HasTodoMarker ([string]$PitIncrementalArg))) { $names += "PitIncrementalArg" }
  }
  foreach ($p in @($RedExemptPatterns)) {
    if (Test-HasTodoMarker ([string]$p)) { $names += "RedExemptPatterns"; break }
  }
  return $names
}

function Test-IsDocPath([string]$relative) {
  return $relative -match '(?i)\.md$' -or $relative.StartsWith("docs/")
}

# Infraestructura de la valla: hooks, adaptadores, motor, config y ficheros de git.
# No es produccion ni tiene un test del diff que pueda ponerse en rojo. La config
# entra aqui porque cambia comandos, no comportamiento; lo que ejecuta lo valida el
# propio full/ci.
function Test-IsVallaPath([string]$relative) {
  if ($relative -match '^\.(valla|agents|claude|cursor)/') { return $true }
  return $relative -in @("scripts/gates.ps1", "scripts/gates.tests.ps1", "scripts/gates.config.ps1", ".gitignore", ".gitattributes")
}

# Cambios no conductuales que no llevan RED: CI, lockfiles, estilos/assets y patrones del proyecto.
function Test-IsRedExemptPath([string]$relative) {
  if ($relative.StartsWith(".github/")) { return $true }
  if ($relative -match '(?i)(^|/)(package-lock\.json|pnpm-lock\.yaml|yarn\.lock)$') { return $true }
  if ($relative -match '(?i)\.(css|scss|sass|less|svg|png|jpe?g|webp|gif|ico|woff2?|ttf|eot)$') { return $true }
  foreach ($pattern in @($RedExemptPatterns)) {
    $rx = [string]$pattern
    if ($rx -and -not (Test-HasTodoMarker $rx) -and ($relative -match $rx)) { return $true }
  }
  return $false
}

# Un test sin comprobaciones tambien se pone en rojo si importa un modulo que aun no
# existe: ese RED no demuestra nada. No cuentan los imports ni los comentarios. Solo se
# miran ficheros con nombre de test: un helper dentro de test/ no lleva asserts.
function Test-LacksAssertion([string]$relative) {
  if (-not (Test-Path -LiteralPath (Join-Path $repoRoot $relative))) { return $false }
  if ((Split-Path $relative -Leaf) -cnotmatch '[._](test|spec)\.|^test_|(Tests?|Spec|IT)\.\w+$' -and $relative -notmatch '(^|/)__tests__/') { return $false }
  return -not (Test-HasAssertion $relative)
}

function Test-HasAssertion([string]$relative) {
  $path = Join-Path $repoRoot $relative
  if (-not (Test-Path -LiteralPath $path)) { return $false }
  foreach ($line in @(Get-Content -LiteralPath $path -Encoding utf8 -ErrorAction SilentlyContinue)) {
    if ($line -match '^\s*(import\b|from\b|//|/\*|\*|#)') { continue }
    if ($line -cmatch $AssertPattern) { return $true }
  }
  return $false
}

# Tests del diff que pierden alguna linea: borrar, saltar o cambiar una comprobacion no es
# lo mismo que anadir. No cuentan imports, comentarios, cierres ni cambios de sangrado.
function Get-ReducedTests([string]$base) {
  $from = ([string](& git merge-base $base HEAD 2>$null)).Trim()
  if (-not $from) { $from = $base }
  $reduced = New-Object System.Collections.Generic.List[string]
  $file = ""
  $header = $true
  foreach ($line in @(& git -c core.quotepath=off diff -w -U0 -M --no-color --no-ext-diff $from 2>$null)) {
    $text = [string]$line
    if ($text.StartsWith("diff --git ")) { $header = $true; $file = ""; continue }
    if ($text.StartsWith("@@")) { $header = $false; continue }
    if ($header) {
      if ($text.StartsWith("--- a/")) { $file = $text.Substring(6).TrimEnd() }
      continue
    }
    if (-not $file -or -not $text.StartsWith("-") -or -not (Test-IsTestFile $file)) { continue }
    if ($text.Substring(1) -match '^\W*$|^\s*(import\b|from\b|//|/\*|\*|#)') { continue }
    if (-not $reduced.Contains($file)) { $reduced.Add($file) }
  }
  return @($reduced)
}

# El full vale si hay un RESULT exit=0 del HEAD actual y ningun fichero del diff es posterior.
function Test-FullIsFresh([string[]]$files) {
  if (-not (Test-Path $timingLog)) { return $false }
  $pattern = '^(\S+) (full|ci) ' + [regex]::Escape($script:headSha) + ' RESULT 0 ms exit=0$'
  $last = @(Get-Content -Path $timingLog -Encoding utf8 -ErrorAction SilentlyContinue | Where-Object { $_ -match $pattern }) | Select-Object -Last 1
  if (-not $last) { return $false }
  $stamp = [datetime]::MinValue
  $raw = ([regex]::Match([string]$last, $pattern)).Groups[1].Value
  if (-not [datetime]::TryParseExact($raw, "yyyy-MM-ddTHH:mm:ss", [Globalization.CultureInfo]::InvariantCulture, [Globalization.DateTimeStyles]::None, [ref]$stamp)) { return $false }
  foreach ($f in $files) {
    $path = Join-Path $repoRoot $f
    if ((Test-Path -LiteralPath $path) -and (Get-Item -LiteralPath $path).LastWriteTime -gt $stamp) { return $false }
  }
  return $true
}

function Test-InGitRef([string]$ref, [string]$relative) {
  & git cat-file -e "${ref}:$relative" 2>$null
  return $LASTEXITCODE -eq 0
}

# Solo en CI: vuelve la produccion del diff a la base, deja los tests de HEAD y exige
# que sus pasadas fallen. Si pasan sin el codigo nuevo, el test no demuestra nada.
function Invoke-RedReplay([string]$base, [string[]]$code) {
  $prod = @($code | Where-Object { -not (Test-IsTestFile $_) })
  $tests = @($code | Where-Object { (Test-IsTestFile $_) -and (Test-Path -LiteralPath (Join-Path $repoRoot $_)) })
  if ($prod.Count -eq 0 -or $tests.Count -eq 0) {
    $log.Add("OK verify: el diff no tiene produccion y tests a la vez; no hay RED que repetir")
    return
  }
  $from = ([string](& git merge-base $base HEAD 2>$null)).Trim()
  if (-not $from) { $from = $base }
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $replayFailed = $false
  try {
    foreach ($f in $prod) {
      if (Test-InGitRef $from $f) {
        & git checkout $from -- $f 2>$null | Out-Null
      } else {
        Remove-Item -LiteralPath (Join-Path $repoRoot $f) -Force -ErrorAction SilentlyContinue
      }
    }
    $replayFailed = Invoke-Fast $tests -Replay
  } finally {
    foreach ($f in $prod) {
      if (Test-InGitRef "HEAD" $f) {
        & git checkout HEAD -- $f 2>$null | Out-Null
      } else {
        & git rm -q --cached --ignore-unmatch -- $f 2>$null | Out-Null
        Remove-Item -LiteralPath (Join-Path $repoRoot $f) -Force -ErrorAction SilentlyContinue
      }
    }
  }
  $sw.Stop()
  if ($replayFailed) {
    $log.Add("OK verify: RED reproducido en CI ($($sw.ElapsedMilliseconds) ms)")
  } else {
    $script:failed = $true
    $log.Add("FALLO verify: los tests del diff pasan sin el codigo nuevo; el RED no se reproduce ($($tests -join ', '))")
  }
}

function Invoke-Verify {
  $base = Get-BaseRef
  if (-not $base) {
    $script:failed = $true
    $log.Add("FALLO verify: no encuentro la rama base (origin/main, origin/master o GITHUB_BASE_SHA)")
    return
  }
  $todo = @(Get-TodoNames)
  if ($todo.Count -gt 0) {
    $script:failed = $true
    $log.Add("FALLO verify: quedan TODO en scripts/gates.config.ps1: $($todo -join ', ')")
  }
  $files = @(Get-ChangedFiles | ForEach-Object { ([string]$_).Replace("\", "/") } | Select-Object -Unique)
  $code = @($files | Where-Object { -not (Test-IsDocPath $_) -and -not (Test-IsVallaPath $_) })
  $diffTests = @($code | Where-Object { Test-IsTestFile $_ })
  $redRequired = @($code | Where-Object { (Test-IsTestFile $_) -or -not (Test-IsRedExemptPath $_) })
  $onlyTests = $diffTests.Count -gt 0 -and $diffTests.Count -eq $code.Count
  $reduced = @()
  if ($onlyTests) { $reduced = @(Get-ReducedTests $base) }
  $skipRed = ($env:VALLA_SKIP_RED -eq "1") -or ($env:VALLA_SKIP_RED -eq "true")
  if ($skipRed) {
    $log.Add("OK verify: RED omitido por VALLA_SKIP_RED (etiqueta de PR)")
  } elseif ($redRequired.Count -eq 0) {
    $log.Add("OK verify: el diff contra $base solo toca documentacion, la valla o rutas exentas; el RED no aplica")
  } elseif ($onlyTests -and $reduced.Count -eq 0) {
    $log.Add("OK verify: el diff solo anade tests; no hay produccion que un RED pueda demostrar")
  } elseif ($onlyTests) {
    $script:failed = $true
    $log.Add("FALLO verify: el diff quita o cambia lineas de tests sin tocar produccion: $($reduced -join ', '). Si es a proposito, pon la etiqueta sin-red en el PR")
  } else {
    # Ni un test borrado ni un helper o un fixture sin comprobaciones demuestran nada.
    $proving = @($diffTests | Where-Object { Test-HasAssertion $_ })
    $empty = @($diffTests | Where-Object { Test-LacksAssertion $_ })
    if ($empty.Count -gt 0) {
      $script:failed = $true
      $log.Add("FALLO verify: tests sin comprobaciones, su RED no demuestra nada: $($empty -join ', ') (si usas otra forma de comprobar, define `$AssertPattern en gates.config.ps1)")
    } elseif ($proving.Count -eq 0) {
      $script:failed = $true
      $log.Add("FALLO verify: el diff contra $base cambia codigo y no trae ningun test con comprobaciones. Si es un refactor puro, pon la etiqueta sin-red en el PR; si usas otra forma de comprobar, define `$AssertPattern en gates.config.ps1")
    } else {
      $log.Add("OK verify: el cambio trae sus tests ($($proving -join ', ')); el RED lo repite el CI")
    }
  }
  if ($env:GITHUB_ACTIONS -eq "true") {
    if (-not $skipRed -and $redRequired.Count -gt 0) { Invoke-RedReplay $base $code }
    $log.Add("OK verify: en CI la suite la corre el modo ci")
  } elseif (Test-FullIsFresh $files) {
    $log.Add("OK verify: full en verde para $script:headSha y sin cambios posteriores")
  } else {
    $existing = @($code | Where-Object { Test-Path -LiteralPath (Join-Path $repoRoot $_) })
    $log.Add("verify: full no esta al dia; fast una vez con $($existing.Count) rutas")
    Invoke-Fast $existing | Out-Null
  }
}

if ($Mode -eq "fast") {
  Invoke-Fast $Route | Out-Null
} elseif ($Mode -eq "verify") {
  Invoke-Verify
} else {
  $i = 0
  foreach ($c in $FullCommands) {
    $i++
    Invoke-Gate "full-$i" $c
  }
  $tool = ([string]$MutationTool).Trim().ToLowerInvariant()
  if ($tool -eq "none") {
    $log.Add("Mutation desactivada en gates.config.ps1 (MutationTool=none).")
  } else {
    $domainFiles = @(Get-ChangedDomainFiles)
    $domainTodo = @($DomainPaths | Where-Object { Test-Todo ([string]$_) }).Count -gt 0
    $rootTodo = ($tool -eq "stryker") -and (Test-Todo ([string]$MutationRoot))
    $rootTodo = $rootTodo -or (($tool -eq "pit") -and (Test-HasTodoMarker ([string]$PitIncrementalArg)))
    if ((Test-Todo $MutationCommand) -or (Test-Todo $tool) -or $domainTodo -or $rootTodo) {
      $script:todoLeft = $true
      $log.Add("OMITIDO mutation: marcador sin rellenar")
    } elseif ($Mode -ne "ci" -and -not [bool]$MutationInFull) {
      $log.Add("Mutation omitida en full (MutationInFull=false); corre en ci.")
    } elseif ($Mode -ne "ci" -and $domainFiles.Count -eq 0) {
      $log.Add("Mutation omitida: el dominio no cambio.")
    } else {
      $mutationCmd = Get-MutationInvocation $Mode $domainFiles
      $log.Add("CMD mutation: $mutationCmd")
      Invoke-Gate "mutation" $mutationCmd
    }
  }
  if ($script:todoLeft) {
    $script:failed = $true
    $log.Add("FALLO marcadores: rellena los TODO de scripts/gates.config.ps1")
  }
  Write-GateResult
}

foreach ($line in $log) { Write-Output $line }
if ($script:failed) { exit 1 }
exit 0
