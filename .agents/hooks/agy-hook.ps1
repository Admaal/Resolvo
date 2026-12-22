# Adaptador de hooks de Antigravity CLI (agy) a los scripts de la valla (.valla/hooks/*.ps1).
# Traduce la entrada de agy al formato que esperan esos scripts y su salida al
# formato de agy. Los scripts de la valla no se tocan: son la unica fuente.
#   -Event guard  PreToolUse (run_command)                      -> guard-shell.ps1
#   -Event post   PostToolUse (write_file/edit_file)            -> post-tool-use.ps1
#   -Event stop   Stop                                          -> stop.ps1 (como mucho 3 vueltas, igual que en Cursor)
# -Script cambia el script de destino. En guard es obligatorio: solo lo lanza la instalacion global.
# Falla en abierto: si la entrada no se entiende, no bloquea nada.
param(
  [Parameter(Mandatory = $true)][ValidateSet("guard", "post", "stop")][string]$Event,
  [string]$Script = ""
)

$ErrorActionPreference = "Continue"
$utf8 = New-Object System.Text.UTF8Encoding $false
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8

$StopLoopLimit = 3

function Emit($object) {
  [Console]::Out.WriteLine(($object | ConvertTo-Json -Compress -Depth 5))
}

function Get-Prop($object, [string]$name) {
  if ($null -eq $object) { return $null }
  if ($object.PSObject.Properties.Name -contains $name) { return $object.$name }
  return $null
}

# Ejecuta un script de la valla con el JSON por stdin y devuelve el ultimo objeto JSON que imprima.
function Invoke-Valla([string]$path, [string]$json, [string]$cwd) {
  $shell = if ($PSVersionTable.PSEdition -eq "Desktop") { "powershell" } else { "pwsh" }
  $psi = New-Object System.Diagnostics.ProcessStartInfo
  $psi.FileName = $shell
  $psi.Arguments = "-NoProfile -ExecutionPolicy Bypass -File `"$path`""
  $psi.WorkingDirectory = $cwd
  $psi.UseShellExecute = $false
  $psi.RedirectStandardInput = $true
  $psi.RedirectStandardOutput = $true
  $psi.RedirectStandardError = $true
  $psi.CreateNoWindow = $true
  $psi.StandardOutputEncoding = $utf8
  $proc = New-Object System.Diagnostics.Process
  $proc.StartInfo = $psi
  [void]$proc.Start()
  $proc.StandardInput.Write($json)
  $proc.StandardInput.Close()
  $errTask = $proc.StandardError.ReadToEndAsync()
  $stdout = $proc.StandardOutput.ReadToEnd()
  $proc.WaitForExit()
  [void]$errTask.Result
  $line = @($stdout -split "`r?`n" | Where-Object { $_.Trim().StartsWith("{") }) | Select-Object -Last 1
  if (-not $line) { return $null }
  try { return ($line | ConvertFrom-Json) } catch { return $null }
}

# guard-shell.ps1 corre en este proceso: arrancar otro PowerShell duplicaba la espera
# de cada comando. Si falla, no bloquea nada.
function Invoke-Guard([string]$path, [string]$json) {
  $writer = New-Object System.IO.StringWriter
  $original = [Console]::Out
  [Console]::SetOut($writer)
  try { & $path -InputJson $json | Out-Null } catch { return $null } finally { [Console]::SetOut($original) }
  $line = @($writer.ToString() -split "`r?`n" | Where-Object { $_.Trim().StartsWith("{") }) | Select-Object -Last 1
  if (-not $line) { return $null }
  try { return ($line | ConvertFrom-Json) } catch { return $null }
}

$inputJson = [Console]::In.ReadToEnd()
if ($inputJson -and $inputJson.Length -gt 0 -and $inputJson[0] -eq [char]0xFEFF) {
  $inputJson = $inputJson.Substring(1)
}
$payload = $null
try { if ($inputJson) { $payload = $inputJson | ConvertFrom-Json } } catch { $payload = $null }
if (-not $payload) { exit 0 }

# Raiz del proyecto: la primera carpeta del workspace de agy; si no viene, el cwd.
$cwd = [string](Get-Prop $payload "cwd")
if (-not $cwd -or -not (Test-Path -LiteralPath $cwd)) { $cwd = (Get-Location).Path }
$root = [string](@(Get-Prop $payload "workspacePaths") | Select-Object -First 1)
if (-not $root -or -not (Test-Path -LiteralPath $root)) { $root = $cwd }

if ($Event -eq "guard" -and -not $Script) { exit 0 }
if (-not $Script) {
  $name = @{ post = "post-tool-use.ps1"; stop = "stop.ps1" }[$Event]
  $Script = Join-Path (Join-Path (Join-Path $root ".valla") "hooks") $name
}
if (-not (Test-Path -LiteralPath $Script)) { exit 0 }

$toolCall = Get-Prop $payload "toolCall"
$toolArgs = Get-Prop $toolCall "args"

switch ($Event) {
  "guard" {
    $command = [string](Get-Prop $toolArgs "CommandLine")
    if (-not $command) { exit 0 }
    $result = Invoke-Guard $Script (@{ command = $command; cwd = $cwd } | ConvertTo-Json -Compress)
    if ($result -and [string](Get-Prop $result "permission") -eq "deny") {
      $reason = [string](Get-Prop $result "agent_message")
      if (-not $reason) { $reason = [string](Get-Prop $result "user_message") }
      Emit @{ decision = "deny"; reason = $reason }
    }
  }
  "post" {
    $file = [string](Get-Prop $toolArgs "Path")
    if (-not $file) { exit 0 }
    $cursorPayload = @{ tool_name = "Write"; tool_input = @{ file_path = $file } } | ConvertTo-Json -Compress
    $result = Invoke-Valla $Script $cursorPayload $root
    $context = [string](Get-Prop $result "additional_context")
    if ($context) {
      # agy no tiene additionalContext en PostToolUse: se anade al resultado de la herramienta.
      $original = [string](Get-Prop $payload "result")
      $combined = if ($original) { "$original`n`n$context" } else { $context }
      Emit @{ overwriteResult = $combined }
    }
  }
  "stop" {
    $conversation = [string](Get-Prop $payload "conversationId")
    if (-not $conversation) { $conversation = "sin-conversacion" }
    $conversation = $conversation -replace '[^A-Za-z0-9_-]', ''
    $counter = Join-Path ([System.IO.Path]::GetTempPath()) "agy-valla-stop-$conversation"
    $loops = 0
    if ([bool](Get-Prop $payload "continuationActive")) {
      try { $loops = [int](Get-Content -LiteralPath $counter -ErrorAction Stop) } catch { $loops = 0 }
    }
    if ($loops -ge $StopLoopLimit) {
      Remove-Item -LiteralPath $counter -ErrorAction SilentlyContinue
      exit 0
    }
    $result = Invoke-Valla $Script (@{ status = "completed" } | ConvertTo-Json -Compress) $root
    $message = [string](Get-Prop $result "followup_message")
    if ($message) {
      Set-Content -LiteralPath $counter -Value ($loops + 1) -Encoding ASCII
      Emit @{ decision = "continue"; reason = $message }
    } else {
      Remove-Item -LiteralPath $counter -ErrorAction SilentlyContinue
    }
  }
}
exit 0
