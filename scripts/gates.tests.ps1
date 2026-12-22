# Comprueba el diff contra la base y la mutación incremental/completa de gates.ps1.
# Cada caso corre una copia parcheada en un repo git temporal.
$ErrorActionPreference = "Stop"
Remove-Item Env:GITHUB_ACTIONS -ErrorAction SilentlyContinue
Remove-Item Env:GITHUB_BASE_SHA -ErrorAction SilentlyContinue

$script:failed = 0
$source = Join-Path $PSScriptRoot "gates.ps1"
$onWindows = ($PSVersionTable.PSEdition -eq "Desktop") -or [bool]$IsWindows
$tempRoot = [System.IO.Path]::GetTempPath()
$okCmd = if ($onWindows) { "cmd /c exit 0" } else { "true" }

function Remove-Tree([string]$path) {
  if ($path -and (Test-Path $path)) {
    if ($onWindows) {
      cmd /c "rmdir /s /q `"$path`"" | Out-Null
    } else {
      Remove-Item -LiteralPath $path -Recurse -Force -ErrorAction SilentlyContinue
    }
  }
}

function Git-Quiet([string]$repo, [string[]]$gitArgs) {
  $previous = $ErrorActionPreference
  $ErrorActionPreference = "Continue"
  & git -C $repo @gitArgs 2>$null | Out-Null
  $code = $LASTEXITCODE
  $ErrorActionPreference = $previous
  if ($code -ne 0) {
    throw "git -C $repo $($gitArgs -join ' ') salio $code"
  }
}

function New-Fixture([string]$tool, [string]$root, [string]$mutation = "") {
  $id = [guid]::NewGuid().ToString("n")
  $repo = Join-Path $tempRoot "gates-$id"
  $origin = Join-Path $tempRoot "origin-$id"
  $previous = $ErrorActionPreference
  $ErrorActionPreference = "Continue"
  & git init -b main $repo 2>$null | Out-Null
  $initCode = $LASTEXITCODE
  if ($initCode -ne 0) {
    New-Item -ItemType Directory -Path $repo -Force | Out-Null
    & git -C $repo init 2>$null | Out-Null
    $initCode = $LASTEXITCODE
    if ($initCode -eq 0) {
      & git -C $repo checkout -b main 2>$null | Out-Null
      $initCode = $LASTEXITCODE
    }
  }
  $ErrorActionPreference = $previous
  if ($initCode -ne 0) { throw "git init salio $initCode" }
  [System.IO.File]::WriteAllText((Join-Path $repo "README.md"), "base`n")
  Git-Quiet $repo @("add", "--", "README.md")
  Git-Quiet $repo @("-c", "user.email=test@example.com", "-c", "user.name=Test", "commit", "-m", "base")
  $previousBare = $ErrorActionPreference
  $ErrorActionPreference = "Continue"
  & git init --bare $origin 2>$null | Out-Null
  $bareCode = $LASTEXITCODE
  $ErrorActionPreference = $previousBare
  if ($bareCode -ne 0) { throw "git init --bare salio $bareCode" }
  Git-Quiet $repo @("remote", "add", "origin", $origin)
  Git-Quiet $repo @("push", "origin", "main")

  if ($onWindows) {
    $recorder = Join-Path $repo "record.cmd"
    [System.IO.File]::WriteAllText($recorder, "@echo off`r`nexit /b 0`r`n")
  } else {
    $recorder = Join-Path $repo "record.sh"
    [System.IO.File]::WriteAllText($recorder, "#!/usr/bin/env bash`nexit 0`n")
    & chmod +x $recorder
  }
  if (-not $mutation) { $mutation = $recorder }
  $config = @'
$LintCommand = "TODO-LINT"
$FastTestCommand = "TODO-TEST"
$FastRoutes = @(
  @{ Prefix = "TODO-DOMAIN-PREFIX"; Command = "TODO-TEST-DOMAIN" },
  @{ Prefix = "TODO-APP-PREFIX"; Command = "TODO-TEST-APP" }
)
$FullCommands = @(
  "TODO-FULL"
)
$MutationCommand = "TODO-MUTATION"
$MutationTool = "TODO-MUTATION-TOOL"
$MutationInFull = $true
$MutationRoot = "TODO-MUTATION-ROOT"
$PitIncrementalArg = ""
$DomainPaths = @("TODO-DOMAIN")
$TestFilePattern = '(?i)(\.(test|spec)\.[^/]+|_test\.[^/]+|Test\.(kt|java)$|__tests__/|(^|/)test/)'
$RedExemptPatterns = @()
'@
  $config = $config.Replace('$MutationTool = "TODO-MUTATION-TOOL"', "`$MutationTool = `"$tool`"")
  $config = $config.Replace('$MutationRoot = "TODO-MUTATION-ROOT"', "`$MutationRoot = `"$root`"")
  $config = $config.Replace('$PitIncrementalArg = ""', '$PitIncrementalArg = "-PpitIncremental=true"')
  $config = $config.Replace('"TODO-MUTATION"', ('"' + $mutation + '"'))
  $config = $config.Replace('"TODO-LINT"', ('"' + $okCmd + '"'))
  $config = $config.Replace('"TODO-TEST-DOMAIN"', ('"' + $okCmd + '"'))
  $config = $config.Replace('"TODO-TEST-APP"', ('"' + $okCmd + '"'))
  $config = $config.Replace('"TODO-TEST"', ('"' + $okCmd + '"'))
  $config = $config.Replace('"TODO-FULL"', ('"' + $okCmd + '"'))
  $config = $config.Replace('"TODO-DOMAIN-PREFIX"', '"src/domain/"')
  $config = $config.Replace('"TODO-APP-PREFIX"', '"src/app/"')
  $config = $config.Replace('@("TODO-DOMAIN")', '@("src/domain/")')
  $scripts = Join-Path $repo "scripts"
  New-Item -ItemType Directory -Path $scripts -Force | Out-Null
  [System.IO.File]::WriteAllText((Join-Path $scripts "gates.ps1"), [System.IO.File]::ReadAllText($source))
  [System.IO.File]::WriteAllText((Join-Path $scripts "gates.config.ps1"), $config)
  # npx y pnpm falsos: el test no descarga ni ejecuta Stryker.
  $bin = Join-Path $repo ".stub-bin"
  New-Item -ItemType Directory -Path $bin -Force | Out-Null
  foreach ($tool in @("npx", "pnpm")) {
    if ($onWindows) {
      [System.IO.File]::WriteAllText((Join-Path $bin "$tool.cmd"), "@echo off`r`nexit /b 0`r`n")
    } else {
      $stub = Join-Path $bin $tool
      [System.IO.File]::WriteAllText($stub, "#!/usr/bin/env bash`nexit 0`n")
      & chmod +x $stub
    }
  }
  [System.IO.File]::WriteAllText((Join-Path $repo ".gitignore"), ".stub-bin/`n.valla/`nrecord.*`n")
  return @{ Repo = $repo; Origin = $origin; Recorder = $recorder; Bin = $bin }
}

function Add-File([string]$repo, [string]$relative, [string]$content) {
  $path = Join-Path $repo ($relative.Replace("/", [string][System.IO.Path]::DirectorySeparatorChar))
  $dir = Split-Path $path
  if (-not (Test-Path $dir)) {
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
  }
  [System.IO.File]::WriteAllText($path, $content)
  Git-Quiet $repo @("add", "--", $relative)
}

function Commit-Msg([string]$repo, [string]$msg) {
  Git-Quiet $repo @("-c", "user.email=test@example.com", "-c", "user.name=Test", "commit", "-m", $msg)
}

function Run-Gates($fx, [string]$mode, [string[]]$routes = @()) {
  $gates = Join-Path (Join-Path $fx.Repo "scripts") "gates.ps1"
  $shell = if ($PSVersionTable.PSEdition -eq "Desktop") { "powershell" } else { "pwsh" }
  $previousPath = $env:PATH
  $env:PATH = $fx.Bin + [System.IO.Path]::PathSeparator + $env:PATH
  try {
    $output = & $shell -NoProfile -File $gates $mode @routes 2>&1 | Out-String
  } finally {
    $env:PATH = $previousPath
  }
  return @{ Output = $output; Code = $LASTEXITCODE }
}

function Get-MutationCmd([string]$output) {
  $match = [regex]::Match($output, '(?m)^CMD mutation: (.+)$')
  if (-not $match.Success) { return $null }
  return $match.Groups[1].Value.Trim()
}

function Invoke-Case([string]$name, [scriptblock]$body) {
  $fx = $null
  try {
    & $body ([ref]$fx)
    Write-Output "OK  $name"
  } catch {
    Write-Output "FAIL $name — $($_.Exception.Message)"
    $script:failed++
  } finally {
    if ($fx -and $fx.Value) {
      Remove-Tree $fx.Value.Repo
      Remove-Tree $fx.Value.Origin
    }
  }
}

Invoke-Case "Test-DomainChangedIncludesCommitsAgainstOriginMain" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Git-Quiet $repo @("checkout", "-b", "feature")
  Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
  Commit-Msg $repo "dominio"
  $tracked = @(& git -C $repo diff --name-only) + @(& git -C $repo diff --name-only --cached)
  $tracked = @($tracked | Where-Object { $_ })
  if ($tracked.Count -gt 0) { throw "el arbol no quedo limpio: $($tracked -join ', ')" }
  $run = Run-Gates $fxRef.Value "full"
  if ($run.Output -match 'dominio no cambio') {
    throw "omitio la mutacion con un commit de dominio sobre origin/main"
  }
  $cmd = Get-MutationCmd $run.Output
  if (-not $cmd) { throw "no escribio CMD mutation. Salida: $($run.Output)" }
  if ($cmd -notmatch '--incremental' -or $cmd -notmatch 'Foo\.ts') {
    throw "comando inesperado: $cmd"
  }
}

Invoke-Case "Test-UncommittedDomainChangeStillRunsMutation" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  $path = [System.IO.Path]::Combine($repo, "src", "domain", "Bar.ts")
  New-Item -ItemType Directory -Path (Split-Path $path) -Force | Out-Null
  [System.IO.File]::WriteAllText($path, "export const n = 2`n")
  $run = Run-Gates $fxRef.Value "full"
  $cmd = Get-MutationCmd $run.Output
  if (-not $cmd) { throw "no escribio CMD mutation. Salida: $($run.Output)" }
  if ($cmd -notmatch '--incremental' -or $cmd -notmatch 'Bar\.ts') {
    throw "comando inesperado: $cmd"
  }
}

Invoke-Case "Test-FullRunsStrykerIncrementalOnChangedDomainFiles" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Git-Quiet $repo @("checkout", "-b", "feature")
  Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
  Add-File $repo "src/domain/Foo.test.ts" "test`n"
  Add-File $repo "notes.md" "nota`n"
  Commit-Msg $repo "diff"
  $run = Run-Gates $fxRef.Value "full"
  $cmd = Get-MutationCmd $run.Output
  if (-not $cmd) { throw "no escribio CMD mutation. Salida: $($run.Output)" }
  if ($cmd -notmatch '--incremental') { throw "falta --incremental: $cmd" }
  if ($cmd -notmatch '--mutate\s+"Foo\.ts"') { throw "el mutate no es solo Foo.ts: $cmd" }
  if ($cmd -match 'Foo\.test\.ts' -or $cmd -match 'notes\.md') {
    throw "el mutate incluye ficheros que no son produccion: $cmd"
  }
}

Invoke-Case "Test-TestOnlyDiffKeepsIncrementalWithoutMutate" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Git-Quiet $repo @("checkout", "-b", "feature")
  Add-File $repo "src/domain/Foo.test.ts" "test`n"
  Commit-Msg $repo "solo test"
  $run = Run-Gates $fxRef.Value "full"
  $cmd = Get-MutationCmd $run.Output
  if (-not $cmd) { throw "no escribio CMD mutation. Salida: $($run.Output)" }
  if ($cmd -notmatch '--incremental') { throw "falta --incremental: $cmd" }
  if ($cmd -match '--mutate') { throw "limito el mutate a un test: $cmd" }
}

Invoke-Case "Test-CiRunsCompleteMutationWithoutIncrementalFlags" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Git-Quiet $repo @("checkout", "-b", "feature")
  Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
  Commit-Msg $repo "dominio"
  $run = Run-Gates $fxRef.Value "ci"
  if ($run.Code -ne 0) { throw "ci salio $($run.Code). Salida: $($run.Output)" }
  $cmd = Get-MutationCmd $run.Output
  if ($cmd -ne $fxRef.Value.Recorder) { throw "ci no uso el comando completo: $cmd" }
  if ($cmd -match '--incremental' -or $cmd -match '--mutate' -or $cmd -match 'withHistory') {
    throw "ci anadio flags incrementales: $cmd"
  }
}

Invoke-Case "Test-FullRunsPitWithHistory" {
  param($fxRef)
  $fxRef.Value = New-Fixture "pit" ""
  $repo = $fxRef.Value.Repo
  Git-Quiet $repo @("checkout", "-b", "feature")
  Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
  Commit-Msg $repo "dominio"
  $full = Run-Gates $fxRef.Value "full"
  $fullCmd = Get-MutationCmd $full.Output
  if (-not $fullCmd -or $fullCmd -notmatch '-PpitIncremental=true') {
    throw "full no activo el historial: $fullCmd"
  }
  if ($fullCmd -match '--incremental' -or $fullCmd -match '--mutate') {
    throw "pit recibio flags de stryker: $fullCmd"
  }
  $ci = Run-Gates $fxRef.Value "ci"
  $ciCmd = Get-MutationCmd $ci.Output
  if ($ciCmd -ne $fxRef.Value.Recorder) { throw "ci no uso el comando completo: $ciCmd" }
  if ($ciCmd -match 'pitIncremental' -or $ciCmd -match 'withHistory') { throw "ci llevo el historial: $ciCmd" }
}

Invoke-Case "Test-FullRecordsHeadSha" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Git-Quiet $repo @("checkout", "-b", "feature")
  Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
  Commit-Msg $repo "dominio"
  $sha = (& git -C $repo rev-parse HEAD).Trim()
  $run = Run-Gates $fxRef.Value "full"
  if ($run.Code -ne 0) { throw "full salio $($run.Code). Salida: $($run.Output)" }
  $logPath = [System.IO.Path]::Combine($repo, ".valla", "hooks", "gate-timings.log")
  if (-not (Test-Path $logPath)) { throw "no escribio gate-timings.log" }
  $lines = @(Get-Content -Path $logPath)
  $result = @($lines | Where-Object { $_ -match [regex]::Escape($sha) -and $_ -match '\bRESULT\b' -and $_ -match 'exit=0' })
  if ($result.Count -lt 1) { throw "sin RESULT del HEAD. Log: $($lines -join ' | ')" }
  foreach ($line in $lines) {
    if ($line -notmatch [regex]::Escape($sha)) { throw "linea sin sha: $line" }
  }
}

Invoke-Case "Test-CiRunsCompleteMutationWithoutDomainChanges" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Git-Quiet $repo @("checkout", "-b", "feature")
  Add-File $repo "notes.md" "nota`n"
  Commit-Msg $repo "sin dominio"
  $run = Run-Gates $fxRef.Value "ci"
  if ($run.Code -ne 0) { throw "ci salio $($run.Code). Salida: $($run.Output)" }
  if ($run.Output -match 'dominio no cambio') { throw "ci omitio la mutacion" }
  $cmd = Get-MutationCmd $run.Output
  if ($cmd -ne $fxRef.Value.Recorder) { throw "ci no corrio la mutacion completa: $cmd" }
}

Invoke-Case "Test-NpxOmitsDoubleDashAndPnpmKeepsIt" {
  param($fxRef)
  foreach ($case in @(@{ Cmd = "npx stryker run"; Sep = $false }, @{ Cmd = "pnpm stryker"; Sep = $true })) {
    $fxRef.Value = New-Fixture "stryker" "src/domain/" $case.Cmd
    $repo = $fxRef.Value.Repo
    Git-Quiet $repo @("checkout", "-b", "feature")
    Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
    Commit-Msg $repo "dominio"
    $run = Run-Gates $fxRef.Value "full"
    $cmd = Get-MutationCmd $run.Output
    $expected = if ($case.Sep) { "$($case.Cmd) -- --incremental" } else { "$($case.Cmd) --incremental" }
    if (-not $cmd -or -not $cmd.StartsWith($expected)) { throw "con '$($case.Cmd)' el comando fue: $cmd" }
    Remove-Tree $fxRef.Value.Repo
    Remove-Tree $fxRef.Value.Origin
  }
}

Invoke-Case "Test-MutateExcludesDeletedAndTestFiles" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Add-File $repo "src/domain/Gone.ts" "export const g = 0`n"
  Commit-Msg $repo "base con Gone"
  Git-Quiet $repo @("push", "origin", "main")
  Git-Quiet $repo @("checkout", "-b", "feature")
  Git-Quiet $repo @("rm", "-q", "--", "src/domain/Gone.ts")
  Add-File $repo "src/domain/Keep.ts" "export const k = 1`n"
  Add-File $repo "src/domain/View.test.tsx" "test`n"
  Add-File $repo "src/domain/util.spec.js" "test`n"
  Add-File $repo "src/domain/__tests__/helper.ts" "test`n"
  Commit-Msg $repo "mezcla"
  $run = Run-Gates $fxRef.Value "full"
  $cmd = Get-MutationCmd $run.Output
  if (-not $cmd) { throw "no escribio CMD mutation. Salida: $($run.Output)" }
  if ($cmd -notmatch '--mutate\s+"Keep\.ts"$') { throw "el mutate no es solo Keep.ts: $cmd" }
}

function Get-TestGates([string]$output) {
  return @([regex]::Matches($output, '(?m)^<< (test[^:]*):') | ForEach-Object { $_.Groups[1].Value })
}

Invoke-Case "Test-FastGroupsRoutesByPrefix" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $run = Run-Gates $fxRef.Value "fast" @("src/domain/A.ts", "src/domain/B.ts", "src/app/C.ts")
  $gates = Get-TestGates $run.Output
  if (($gates -join ",") -ne "test[src/domain/],test[src/app/]") { throw "pasadas inesperadas: $($gates -join ','). Salida: $($run.Output)" }
}

Invoke-Case "Test-FastRunsDefaultOnlyForUnmatchedRoute" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $run = Run-Gates $fxRef.Value "fast" @("src/domain/A.ts", "README.md")
  $gates = Get-TestGates $run.Output
  if (($gates -join ",") -ne "test[src/domain/],test") { throw "pasadas inesperadas: $($gates -join ',')" }
  $none = Get-TestGates (Run-Gates $fxRef.Value "fast").Output
  if (($none -join ",") -ne "test") { throw "sin rutas debe correr solo la suite por defecto: $($none -join ',')" }
}

function Set-CopiedCommand([string]$repo, [string]$old, [string]$new) {
  $path = Join-Path (Join-Path $repo "scripts") "gates.config.ps1"
  $text = [System.IO.File]::ReadAllText($path)
  if (-not $text.Contains($old)) { throw "no encontre el comando: $old" }
  [System.IO.File]::WriteAllText($path, $text.Replace($old, $new))
}

function Use-FailingTestCommands([string]$repo) {
  $fail = if ($onWindows) { "cmd /c exit 7" } else { "exit 7" }
  Set-CopiedCommand $repo ('@{ Prefix = "src/domain/"; Command = "' + $okCmd + '" }') ('@{ Prefix = "src/domain/"; Command = "' + $fail + '" }')
  Set-CopiedCommand $repo ('$FastTestCommand = "' + $okCmd + '"') ('$FastTestCommand = "' + $fail + '"')
}

# La evidencia del RED es la repeticion en CI: fast no lleva ningun registro aparte.
Invoke-Case "Test-FastLeavesNoEvidenceFile" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Use-FailingTestCommands $repo
  $run = Run-Gates $fxRef.Value "fast" @("src/domain/Foo.test.ts")
  if ($run.Code -eq 0) { throw "fast debio fallar. Salida: $($run.Output)" }
  $extra = @(Get-ChildItem -LiteralPath (Join-Path $repo ".valla") -File -Force)
  if ($extra.Count -gt 0) { throw "fast dejo $($extra.Name -join ', ') en .valla/" }
}

Invoke-Case "Test-GatesFailsWithoutConfig" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Remove-Item (Join-Path (Join-Path $repo "scripts") "gates.config.ps1") -Force
  $run = Run-Gates $fxRef.Value "fast" @("src/domain/Foo.ts")
  if ($run.Code -eq 0) { throw "sin config salio 0" }
  if ($run.Output -notmatch 'gates\.config\.ps1') { throw "no nombra la config: $($run.Output)" }
}

# --- verify: comprobaciones mecanicas que antes hacia el verificador ---------

# RESULT de full con exito para el HEAD actual, con fecha futura: ningun fichero es posterior.
function Write-FreshResult([string]$repo) {
  $dir = [System.IO.Path]::Combine($repo, ".valla", "hooks")
  if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
  $sha = ([string](& git -C $repo rev-parse HEAD)).Trim()
  $stamp = (Get-Date).AddHours(1).ToString("yyyy-MM-ddTHH:mm:ss")
  [System.IO.File]::WriteAllText((Join-Path $dir "gate-timings.log"), "$stamp full $sha RESULT 0 ms exit=0`n")
}

# El fixture deja scripts/ y .gitignore sin commitear; en un repo real estan en la base.
function Publish-Scaffold($fx) {
  Git-Quiet $fx.Repo @("add", "--", ".gitignore", "scripts")
  Commit-Msg $fx.Repo "scaffold"
  Git-Quiet $fx.Repo @("push", "origin", "main")
}

function New-FeatureCommit($fx) {
  Add-File $fx.Repo "src/domain/Foo.ts" "export const n = 1`n"
  Add-File $fx.Repo "src/domain/Foo.test.ts" "expect(n).toBe(1)`n"
  Commit-Msg $fx.Repo "feature"
}

# La pasada de src/domain/ solo pasa si existe src/domain/Foo.ts: depende de la produccion.
function Use-FooDependentDomainCommand([string]$repo) {
  $needsFoo = if ($onWindows) { 'cmd /c if exist src\domain\Foo.ts (exit 0) else (exit 1)' } else { 'test -f src/domain/Foo.ts' }
  Set-CopiedCommand $repo ('@{ Prefix = "src/domain/"; Command = "' + $okCmd + '" }') ('@{ Prefix = "src/domain/"; Command = "' + $needsFoo + '" }')
}

function Run-GatesCi($fx) {
  $env:GITHUB_ACTIONS = "true"
  try { return (Run-Gates $fx "verify") } finally { Remove-Item Env:GITHUB_ACTIONS -ErrorAction SilentlyContinue }
}

function Get-TreeState([string]$repo) {
  return ((& git -C $repo status --porcelain --untracked-files=all 2>$null) -join "`n")
}

Invoke-Case "Test-VerifyFailsOnTodoConfig" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  $repo = $fxRef.Value.Repo
  Set-CopiedCommand $repo ('$LintCommand = "' + $okCmd + '"') '$LintCommand = "TODO-LINT"'
  New-FeatureCommit $fxRef.Value
  Write-FreshResult $repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -eq 0) { throw "verify salio 0 con un TODO. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'TODO') { throw "no nombra el TODO: $($run.Output)" }
}

# En local no se repite el RED, pero un cambio de codigo tiene que traer su test.
Invoke-Case "Test-VerifyRequiresTestInDiff" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  $repo = $fxRef.Value.Repo
  Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
  Commit-Msg $repo "sin test"
  Write-FreshResult $repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -eq 0) { throw "verify salio 0 con codigo sin test. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'FALLO verify:.*ningun test' -or $run.Output -notmatch 'sin-red') { throw "no explica que falta el test ni como eximirlo: $($run.Output)" }
  Add-File $repo "src/domain/Foo.test.ts" "expect(n).toBe(1)`n"
  Commit-Msg $repo "con test"
  Write-FreshResult $repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -ne 0) { throw "verify fallo con codigo y test. Salida: $($run.Output)" }
}

# Un helper o un fixture dentro de test/ no comprueba nada por si solo.
Invoke-Case "Test-VerifyHelperAloneIsNotATest" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  $repo = $fxRef.Value.Repo
  Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
  Add-File $repo "src/domain/test/fixtures/data.json" "{}`n"
  Add-File $repo "src/domain/test/helper.ts" "// expect(n)`nexport const x = 1`n"
  Commit-Msg $repo "codigo con un fixture"
  Write-FreshResult $repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -eq 0) { throw "un fixture conto como test. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'FALLO verify:.*ningun test') { throw "no explica que falta el test: $($run.Output)" }
}

# Borrar un test no cuenta como traer uno.
Invoke-Case "Test-VerifyDeletedTestIsNotATest" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Add-File $repo "src/domain/Foo.test.ts" "expect(n).toBe(1)`n"
  Publish-Scaffold $fxRef.Value
  Git-Quiet $repo @("rm", "-q", "--", "src/domain/Foo.test.ts")
  Add-File $repo "src/domain/Foo.ts" "export const n = 2`n"
  Commit-Msg $repo "cambia codigo y borra su test"
  Write-FreshResult $repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -eq 0) { throw "verify acepto codigo que borra su test. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifySkipsRedForDocsOnlyDiff" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-File $fxRef.Value.Repo "docs/guia.md" "guia`n"
  Add-File $fxRef.Value.Repo "README.md" "base y mas`n"
  Commit-Msg $fxRef.Value.Repo "docs"
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -ne 0) { throw "un diff solo de docs exigio RED. Salida: $($run.Output)" }
}

# Un PR que solo actualiza la valla (actualizar-valla.ps1) no tiene produccion ni tests.
function Add-VallaUpdate($fx) {
  $hooks = [System.IO.Path]::Combine($fx.Repo, ".valla", "hooks")
  New-Item -ItemType Directory -Path $hooks -Force | Out-Null
  [System.IO.File]::WriteAllText((Join-Path $hooks "stop.ps1"), "# stop nuevo`n")
  [System.IO.File]::AppendAllText([System.IO.Path]::Combine($fx.Repo, "scripts", "gates.ps1"), "`n# motor nuevo`n")
  # El fixture ignora .valla/ entero; en un proyecto real los hooks se versionan.
  Git-Quiet $fx.Repo @("add", "-f", "--", ".valla/hooks/stop.ps1", "scripts/gates.ps1")
}

Invoke-Case "Test-VerifySkipsRedForVallaOnlyDiff" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-VallaUpdate $fxRef.Value
  Commit-Msg $fxRef.Value.Repo "valla"
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -ne 0) { throw "un diff solo de la valla exigio RED. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifyStillNeedsRedWhenVallaDiffTouchesCode" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-VallaUpdate $fxRef.Value
  Add-File $fxRef.Value.Repo "src/domain/Foo.ts" "export const n = 1`n"
  Commit-Msg $fxRef.Value.Repo "valla y codigo"
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -eq 0) { throw "verify salio 0 sin RED con produccion en el diff. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'FALLO.*RED') { throw "no explica que falta el RED: $($run.Output)" }
}

Invoke-Case "Test-VerifyFailsWithoutBase" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Git-Quiet $fxRef.Value.Repo @("remote", "remove", "origin")
  New-FeatureCommit $fxRef.Value
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -eq 0) { throw "verify salio 0 sin rama base. Salida: $($run.Output)" }
  if ($run.Output -notmatch '(?i)rama base') { throw "no explica que falta la rama base: $($run.Output)" }
}

Invoke-Case "Test-VerifyRunsFastOnceWhenFullIsStale" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  New-FeatureCommit $fxRef.Value
  $run = Run-Gates $fxRef.Value "verify"
  $gates = Get-TestGates $run.Output
  if (($gates -join ",") -ne "test[src/domain/]") { throw "esperaba una sola pasada de fast con todas las rutas: $($gates -join ','). Salida: $($run.Output)" }
  if ($run.Code -ne 0) { throw "verify fallo con fast en verde. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifySkipsFastWhenFullIsFresh" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  New-FeatureCommit $fxRef.Value
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Output -match '(?m)^<< (lint|test)') { throw "relanzo fast con full al dia. Salida: $($run.Output)" }
  if ($run.Code -ne 0) { throw "verify fallo. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifySkipsFastInCi" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Use-FooDependentDomainCommand $fxRef.Value.Repo
  Publish-Scaffold $fxRef.Value
  New-FeatureCommit $fxRef.Value
  $env:GITHUB_ACTIONS = "true"
  try {
    $run = Run-Gates $fxRef.Value "verify"
  } finally {
    Remove-Item Env:GITHUB_ACTIONS -ErrorAction SilentlyContinue
  }
  if ($run.Output -match '(?m)^<< (lint|test)') { throw "relanzo fast en CI. Salida: $($run.Output)" }
  if ($run.Code -ne 0) { throw "verify fallo en CI. Salida: $($run.Output)" }
}

# --- verify en CI: repite el RED con la produccion de la base ----------------

Invoke-Case "Test-VerifyCiReplaysRed" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Use-FooDependentDomainCommand $fxRef.Value.Repo
  Publish-Scaffold $fxRef.Value
  New-FeatureCommit $fxRef.Value
  $run = Run-GatesCi $fxRef.Value
  if ($run.Code -ne 0) { throw "verify fallo con un RED que se reproduce. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'RED reproducido en CI') { throw "no repitio el RED. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifyCiRejectsRedThatDoesNotReplay" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  New-FeatureCommit $fxRef.Value
  $run = Run-GatesCi $fxRef.Value
  if ($run.Code -eq 0) { throw "verify acepto un RED que no se reproduce. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'el RED no se reproduce') { throw "no explica el motivo. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifyCiReplayRestoresTree" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  Use-FooDependentDomainCommand $repo
  Add-File $repo "src/domain/Bar.ts" "export const b = 1`n"
  Add-File $repo "src/domain/Old.ts" "export const o = 1`n"
  Publish-Scaffold $fxRef.Value
  Add-File $repo "src/domain/Bar.ts" "export const b = 2`n"
  Git-Quiet $repo @("rm", "-q", "--", "src/domain/Old.ts")
  New-FeatureCommit $fxRef.Value
  $before = Get-TreeState $repo
  $run = Run-GatesCi $fxRef.Value
  $after = Get-TreeState $repo
  if ($run.Output -notmatch 'RED reproducido en CI') { throw "no repitio el RED. Salida: $($run.Output)" }
  if (-not (Test-Path (Join-Path $repo "src\domain\Foo.ts"))) { throw "Foo.ts no volvio" }
  if (Test-Path (Join-Path $repo "src\domain\Old.ts")) { throw "Old.ts se quedo repuesto" }
  $bar = [System.IO.File]::ReadAllText((Join-Path $repo "src\domain\Bar.ts"))
  if ($bar.Trim() -ne "export const b = 2") { throw "Bar.ts no es la version de HEAD: $bar" }
  if ($before -ne $after) { throw "git status cambio.`nAntes:`n$before`nDespues:`n$after" }
}

Invoke-Case "Test-VerifyCiSkipsReplayWithoutProduction" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-File $fxRef.Value.Repo "src/domain/Foo.test.ts" "expect(1).toBe(1)`n"
  Commit-Msg $fxRef.Value.Repo "solo test"
  $run = Run-GatesCi $fxRef.Value
  if ($run.Output -match '(?m)^<< replay') { throw "repitio sin produccion en el diff. Salida: $($run.Output)" }
  if ($run.Code -ne 0) { throw "verify fallo. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifyLocalDoesNotReplay" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  New-FeatureCommit $fxRef.Value
  Write-FreshResult $fxRef.Value.Repo
  $before = Get-TreeState $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Output -match '(?m)^<< replay') { throw "repitio en local. Salida: $($run.Output)" }
  if ($run.Code -ne 0) { throw "verify fallo en local. Salida: $($run.Output)" }
  if ((Get-TreeState $fxRef.Value.Repo) -ne $before) { throw "verify local toco el arbol" }
}

Invoke-Case "Test-VerifySkipsRedForCiStylesAndLockfiles" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-File $fxRef.Value.Repo ".github/workflows/extra.yml" "name: extra`n"
  Add-File $fxRef.Value.Repo "src/styles/app.css" "body { color: black; }`n"
  Add-File $fxRef.Value.Repo "assets/logo.svg" "<svg/>`n"
  Add-File $fxRef.Value.Repo "package-lock.json" "{}`n"
  Commit-Msg $fxRef.Value.Repo "ci estilos y lockfile"
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -ne 0) { throw "un diff solo de CI, estilos y lockfile exigio RED. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifySkipsRedForConfiguredExemptPatterns" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $cfg = Join-Path (Join-Path $fxRef.Value.Repo "scripts") "gates.config.ps1"
  [System.IO.File]::AppendAllText($cfg, "`n`$RedExemptPatterns = @('^infra/', '(^|/)Dockerfile$')`n")
  Publish-Scaffold $fxRef.Value
  Add-File $fxRef.Value.Repo "infra/main.tf" "resource `"null`" `"x`" {}`n"
  Add-File $fxRef.Value.Repo "Dockerfile" "FROM node:22`n"
  Commit-Msg $fxRef.Value.Repo "infra"
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -ne 0) { throw "un diff cubierto por RedExemptPatterns exigio RED. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifyStillChecksRedWhenExemptDiffIncludesTest" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-File $fxRef.Value.Repo "src/styles/app.css" "body { color: red; }`n"
  Add-File $fxRef.Value.Repo "src/styles/app.test.ts" "expect(1).toBe(1)`n"
  Commit-Msg $fxRef.Value.Repo "estilo con test"
  $run = Run-GatesCi $fxRef.Value
  if ($run.Code -eq 0) { throw "verify salio 0 sin RED pese a incluir un test en el diff. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'el RED no se reproduce') { throw "no explica que el RED no se reproduce: $($run.Output)" }
}

Invoke-Case "Test-VerifySkipsRedWhenEnvFlagSetForPrLabel" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-File $fxRef.Value.Repo "src/domain/Foo.ts" "export const n = 1`n"
  Commit-Msg $fxRef.Value.Repo "refactor puro"
  Write-FreshResult $fxRef.Value.Repo
  $env:VALLA_SKIP_RED = "1"
  try {
    $run = Run-Gates $fxRef.Value "verify"
  } finally {
    Remove-Item Env:VALLA_SKIP_RED -ErrorAction SilentlyContinue
  }
  if ($run.Code -ne 0) { throw "verify fallo con VALLA_SKIP_RED=1. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'RED omitido') { throw "no registra que el RED fue omitido. Salida: $($run.Output)" }
}

function New-CommitWithTest($fx, [string]$test) {
  Add-File $fx.Repo "src/domain/Foo.ts" "export const n = 1`n"
  Add-File $fx.Repo "src/domain/Foo.test.ts" $test
  Commit-Msg $fx.Repo "feature"
}

# Un test sin comprobaciones se pone en rojo solo porque falta el modulo que importa.
Invoke-Case "Test-VerifyRejectsRedTestWithoutAssertions" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Use-FooDependentDomainCommand $fxRef.Value.Repo
  Publish-Scaffold $fxRef.Value
  New-CommitWithTest $fxRef.Value "import { expect, test } from 'vitest'`nimport { n } from './Foo'`n// expect(n).toBe(1)`ntest('should assert that n works', () => { n })`n"
  $run = Run-GatesCi $fxRef.Value
  if ($run.Code -eq 0) { throw "verify acepto un test sin comprobaciones. Salida: $($run.Output)" }
  if ($run.Output -notmatch 'FALLO verify:.*sin comprobaciones.*src/domain/Foo\.test\.ts') { throw "no nombra el test vacio. Salida: $($run.Output)" }
}

Invoke-Case "Test-VerifyAcceptsAssertionsOfOtherStacks" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  $samples = @("assert.equal(n, 1)", "assertThat(n).isEqualTo(1);", "n shouldBe 1", "verify(repo).save(n);", "assert n == 1", "mvc.perform(x).andExpect(ok());", "t.Fatal(n)", "XCTAssertEqual(n, 1)", "assert_equal 1, n", "n.Should().Be(1);", "n | Should -Be 1", "require.NoError(t, err)")
  foreach ($sample in $samples) {
    New-CommitWithTest $fxRef.Value "$sample`n"
    Write-FreshResult $fxRef.Value.Repo
    $run = Run-Gates $fxRef.Value "verify"
    if ($run.Code -ne 0) { throw "rechazo '$sample'. Salida: $($run.Output)" }
  }
}

Invoke-Case "Test-VerifyUsesProjectAssertPattern" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $cfg = Join-Path (Join-Path $fxRef.Value.Repo "scripts") "gates.config.ps1"
  [System.IO.File]::AppendAllText($cfg, "`n`$AssertPattern = 'comprueba\('`n")
  Publish-Scaffold $fxRef.Value
  New-CommitWithTest $fxRef.Value "comprueba(n)`n"
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -ne 0) { throw "no uso AssertPattern de la config. Salida: $($run.Output)" }
}

# Un helper dentro de test/ no lleva asserts y no es un test vacio.
Invoke-Case "Test-VerifyIgnoresTestHelpersWithoutAssertions" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-File $fxRef.Value.Repo "src/domain/test/helper.ts" "export const x = 1`n"
  New-FeatureCommit $fxRef.Value
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -ne 0) { throw "trato un helper como test vacio. Salida: $($run.Output)" }
}

# Cubrir comportamiento que ya existe nunca da rojo: no hay produccion que demostrar.
Invoke-Case "Test-VerifyAllowsTestOnlyDiffWithoutRed" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  Publish-Scaffold $fxRef.Value
  Add-File $fxRef.Value.Repo "src/domain/Foo.test.ts" "expect(1).toBe(1)`n"
  Commit-Msg $fxRef.Value.Repo "solo test"
  Write-FreshResult $fxRef.Value.Repo
  $run = Run-Gates $fxRef.Value "verify"
  if ($run.Code -ne 0) { throw "exigio RED a un diff que solo anade tests. Salida: $($run.Output)" }
}

# Anadir tests no pide RED; quitarlos o aflojarlos si, o la etiqueta sin-red.
foreach ($weak in @(
  @{ Name = "Deleted"; Text = $null; Want = 1 },
  @{ Name = "Weakened"; Text = "import { n } from './Foo'`nit('a', () => { expect(n).toBeDefined() })`n"; Want = 1 },
  @{ Name = "Skipped"; Text = "import { n } from './Foo'`nit.skip('a', () => { expect(n).toBe(1) })`n"; Want = 1 },
  @{ Name = "Extended"; Text = "import { n, m } from './Foo'`nit('a', () => { expect(n).toBe(1) })`nit('b', () => { expect(m).toBe(2) })`n"; Want = 0 })) {
  $script:weakCase = $weak
  Invoke-Case "Test-VerifyTestOnlyDiff$($weak.Name)" {
    param($fxRef)
    $fxRef.Value = New-Fixture "stryker" "src/domain/"
    $repo = $fxRef.Value.Repo
    Add-File $repo "src/domain/Foo.test.ts" "import { n } from './Foo'`nit('a', () => { expect(n).toBe(1) })`n"
    Publish-Scaffold $fxRef.Value
    if ($null -eq $script:weakCase.Text) {
      Git-Quiet $repo @("rm", "-q", "--", "src/domain/Foo.test.ts")
    } else {
      Add-File $repo "src/domain/Foo.test.ts" $script:weakCase.Text
    }
    Commit-Msg $repo "cambia tests"
    Write-FreshResult $repo
    $run = Run-Gates $fxRef.Value "verify"
    if ($run.Code -ne $script:weakCase.Want) { throw "verify salio $($run.Code) y se esperaba $($script:weakCase.Want). Salida: $($run.Output)" }
    if ($script:weakCase.Want -eq 1 -and $run.Output -notmatch 'sin-red') { throw "no dice como autorizarlo. Salida: $($run.Output)" }
  }
}

Invoke-Case "Test-MutationNoneSkipsMutationInFullCiAndVerify" {
  param($fxRef)
  $fxRef.Value = New-Fixture "none" ""
  $repo = $fxRef.Value.Repo
  Set-CopiedCommand $repo ('$MutationCommand = "' + $fxRef.Value.Recorder + '"') '$MutationCommand = ""'
  Set-CopiedCommand $repo '$PitIncrementalArg = "-PpitIncremental=true"' '$PitIncrementalArg = ""'
  Set-CopiedCommand $repo '$DomainPaths = @("src/domain/")' '$DomainPaths = @()'
  Publish-Scaffold $fxRef.Value
  New-FeatureCommit $fxRef.Value
  $full = Run-Gates $fxRef.Value "full"
  if ($full.Code -ne 0) { throw "full fallo con MutationTool=none. Salida: $($full.Output)" }
  if (Get-MutationCmd $full.Output) { throw "full corrio mutacion con MutationTool=none: $($full.Output)" }
  if ($full.Output -notmatch 'Mutation desactivada') { throw "full no indica mutacion desactivada: $($full.Output)" }
  $ci = Run-Gates $fxRef.Value "ci"
  if ($ci.Code -ne 0) { throw "ci fallo con MutationTool=none. Salida: $($ci.Output)" }
  if (Get-MutationCmd $ci.Output) { throw "ci corrio mutacion con MutationTool=none: $($ci.Output)" }
  $verify = Run-Gates $fxRef.Value "verify"
  if ($verify.Code -ne 0) { throw "verify fallo con MutationTool=none. Salida: $($verify.Output)" }
}

Invoke-Case "Test-MutationInFullFalseSkipsFullAndRunsInCi" {
  param($fxRef)
  $fxRef.Value = New-Fixture "stryker" "src/domain/"
  $repo = $fxRef.Value.Repo
  $cfg = Join-Path (Join-Path $repo "scripts") "gates.config.ps1"
  [System.IO.File]::AppendAllText($cfg, "`n`$MutationInFull = `$false`n")
  Git-Quiet $repo @("checkout", "-b", "feature")
  Add-File $repo "src/domain/Foo.ts" "export const n = 1`n"
  Commit-Msg $repo "dominio"
  $full = Run-Gates $fxRef.Value "full"
  if ($full.Code -ne 0) { throw "full fallo con MutationInFull=false. Salida: $($full.Output)" }
  if (Get-MutationCmd $full.Output) { throw "full corrio mutacion con MutationInFull=false: $($full.Output)" }
  if ($full.Output -notmatch 'Mutation omitida en full') { throw "full no explica por que omitio mutacion: $($full.Output)" }
  $ci = Run-Gates $fxRef.Value "ci"
  if ($ci.Code -ne 0) { throw "ci fallo con MutationInFull=false. Salida: $($ci.Output)" }
  $ciCmd = Get-MutationCmd $ci.Output
  if ($ciCmd -ne $fxRef.Value.Recorder) { throw "ci no corrio la mutacion completa: $ciCmd" }
}

Invoke-Case "Test-PitAllowsEmptyIncrementalArg" {
  param($fxRef)
  $fxRef.Value = New-Fixture "pit" ""
  $repo = $fxRef.Value.Repo
  Set-CopiedCommand $repo '$PitIncrementalArg = "-PpitIncremental=true"' '$PitIncrementalArg = ""'
  Publish-Scaffold $fxRef.Value
  New-FeatureCommit $fxRef.Value
  $full = Run-Gates $fxRef.Value "full"
  if ($full.Code -ne 0) { throw "full fallo con PitIncrementalArg vacio. Salida: $($full.Output)" }
  $cmd = Get-MutationCmd $full.Output
  if ($cmd -ne $fxRef.Value.Recorder) { throw "comando pit inesperado: '$cmd'" }
  $verify = Run-Gates $fxRef.Value "verify"
  if ($verify.Code -ne 0) { throw "verify marco PitIncrementalArg vacio como TODO. Salida: $($verify.Output)" }
}

# El primer comando de Gradle deja un daemon vivo. Si hereda la salida del gate, el hook
# no termina hasta que el daemon muere.
if ($onWindows) {
  Invoke-Case "Test-GateDoesNotWaitForBackgroundProcess" {
    param($fxRef)
    $fxRef.Value = New-Fixture "none" ""
    $repo = $fxRef.Value.Repo
    $daemon = Join-Path $repo "record-daemon.cmd"
    [System.IO.File]::WriteAllText($daemon, "@echo off`r`nstart /b ping -n 25 127.0.0.1 >nul`r`necho desde-el-gate`r`nexit /b 3`r`n")
    Set-CopiedCommand $repo ('$LintCommand = "' + $okCmd + '"') ('$LintCommand = "call ' + $daemon.Replace('\', '/') + '"')
    $sw = [Diagnostics.Stopwatch]::StartNew()
    $result = Run-Gates $fxRef.Value "fast"
    $sw.Stop()
    if ($sw.Elapsed.TotalSeconds -gt 15) { throw "el gate espero al proceso de fondo: $($sw.Elapsed.TotalSeconds) s" }
    if ($result.Code -ne 1 -or $result.Output -notmatch 'exit 3') { throw "no conserva el codigo del comando. Salida: $($result.Output)" }
    if ($result.Output -notmatch 'desde-el-gate') { throw "no conserva la salida del comando. Salida: $($result.Output)" }
  }

  Invoke-Case "Test-GateRunsCommandWithNonAsciiPath" {
    param($fxRef)
    $fxRef.Value = New-Fixture "none" ""
    $repo = $fxRef.Value.Repo
    $dir = Join-Path $repo "a$([char]0xF1)o"
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
    [System.IO.File]::WriteAllText((Join-Path $dir "f.txt"), "hola")
    Set-CopiedCommand $repo ('$LintCommand = "' + $okCmd + '"') '$LintCommand = "type a$([char]0xF1)o\f.txt"'
    $result = Run-Gates $fxRef.Value "fast"
    if ($result.Code -ne 0) { throw "una ruta con tilde o enie llega rota al comando. Salida: $($result.Output)" }
  }
}

if ($script:failed -gt 0) { exit 1 }
exit 0
