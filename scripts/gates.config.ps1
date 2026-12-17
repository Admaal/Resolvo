# Config de la valla de Resolvo. El comando de actualizacion del kit
# sustituye scripts/gates.ps1 (el motor) y nunca toca este fichero.

# Stack: Java 21 + Spring Boot 4.2.0, Gradle wrapper en backend/ (ADR-0014, ADR-0010).
# Los comandos corren desde la raiz del repo: cada uno entra en backend/ primero.
$isWindowsOs = ([System.IO.Path]::DirectorySeparatorChar -eq '\')
if ($isWindowsOs) {
  # .\ explicito: Claude Code fija NoDefaultCurrentDirectoryInExePath=1 y cmd no busca en el directorio actual.
  $Gradle = "cd backend && .\gradlew.bat"
} else {
  $Gradle = "cd backend && bash ./gradlew"
}

# Sin linter propio: compilar main y test es la comprobacion estatica minima.
$LintCommand = "$Gradle classes testClasses --console=plain"
$FastTestCommand = "$Gradle test -Pfast --console=plain"
$FastRoutes = @(
  @{
    Prefix = "backend/src/main/java/com/admaal/resolvo/domain/"
    Command = "$Gradle test -Pfast --console=plain --tests `"com.admaal.resolvo.domain.*`" --tests `"com.admaal.resolvo.architecture.*`""
  },
  @{
    Prefix = "backend/src/main/java/com/admaal/resolvo/application/"
    Command = "$Gradle test -Pfast --console=plain --tests `"com.admaal.resolvo.application.*`" --tests `"com.admaal.resolvo.architecture.*`""
  },
  @{
    Prefix = "backend/src/test/java/com/admaal/resolvo/architecture/"
    Command = "$Gradle test -Pfast --console=plain --tests `"com.admaal.resolvo.architecture.*`""
  },
  @{
    Prefix = "backend/src/main/java/com/admaal/resolvo/infrastructure/"
    Command = "$Gradle test -Pfast --console=plain"
  },
  @{
    Prefix = "backend/src/test/java/com/admaal/resolvo/infrastructure/"
    Command = "$Gradle test -Pfast --console=plain"
  },
  @{
    Prefix = "frontend/"
    Command = "cd frontend && npm test"
  }
)
$FullCommands = @(
  "$Gradle test --console=plain"
)
$MutationCommand = "$Gradle pitest --console=plain"
# stryker | pit | none
$MutationTool = "pit"
# PIT 1.30+ no incluye historial incremental gratuito: queda solo en `ci` para no frenar `stop`.
$MutationInFull = $false
$MutationRoot = ""
$PitIncrementalArg = ""
$DomainPaths = @(
  "backend/src/main/java/com/admaal/resolvo/domain/",
  "backend/src/main/java/com/admaal/resolvo/application/"
)
$TestFilePattern = '(?i)(\.(test|spec)\.[^/]+|_test\.[^/]+|Test\.(kt|java)$|__tests__/|(^|/)test/)'
$RedExemptPatterns = @()
