# Resolvo

Helpdesk B2B multi-tenant para equipos de soporte, en solitario y como portfolio. El producto está en [docs/producto.md](docs/producto.md) y las decisiones técnicas en [docs/adr/](docs/adr/).

Este archivo es la fuente de verdad de la fase, de la valla y de los riesgos abiertos: solo lo vigente. La historia (PRs, runs, cifras de cada gate, qué se comprobó en la demo) vive en [docs/bitacora.md](docs/bitacora.md) y el resumen por fase en [docs/fases.md](docs/fases.md). Al cerrar un trabajo se añade su entrada a la bitácora y aquí solo cambia lo que siga abierto o lo que haya que saber antes de tocar el código.

## Fase actual

**Fases 0 a 6 hechas y desplegadas. No hay fase en curso.** Después vinieron el pulido de la SPA y, el 2026-11-30, el endurecimiento tras la auditoría de seguridad (PRs #73 a #77).

La demo corre en https://resolvo-6lc.pages.dev: SPA en Cloudflare Pages con una Pages Function que hace de proxy `/api` a la API en Render Free (Docker, Frankfurt) y Postgres con pgvector en Neon Free. Migraciones V1 a V16 (V16 añade `fragmento.busqueda` `tsvector` + GIN para búsqueda híbrida RRF). El ticket de V14 es RS-10 en la demo y RS-7 en una base nueva. Ping cada 5 minutos con GitHub Actions.

Antes de tocar nada:

- **IA como perfil:** sin `gemini` no se carga Spring AI y los endpoints de IA responden 503 (ADR-0006). Spring AI 2 no mezcla las opciones de la petición con las configuradas: se parte de `chat.getOptions()` (ADR-0014). Embeddings `gemini-embedding-001` a 768 (ADR-0007). Resiliencia nativa de Spring Boot 4 (`@EnableResilientMethods`, `@Retryable` en embeddings y `@ConcurrencyLimit` en embeddings y chat) en `ConfiguracionGemini`.
- **Evals:** `backend\gradlew.bat -p backend evals` y [evals.yml](.github/workflows/evals.yml) llaman a Gemini real (clasificación, RAG híbrido, *LLM-as-a-judge* de fidelidad e inyección indirecta) y **no forman parte** de `Gate obligatorio` (ADR-0011). Necesitan `RESOLVO_GEMINI_API_KEY`; en local no suele estar: `gh workflow run evals.yml --ref <rama>`.
- **Eventos:** outbox en Postgres e idempotencia por consumidor (ADR-0008). Métricas de la IA en `GET /api/metricas/ia`, solo ADMIN (ADR-0012).
- **Límites y presupuesto:** seguridad de la IA, límites de uso y presupuesto diario por organización en ADR-0013. Los límites viven en Postgres (`limite_marca`): IA, login, comentarios y altas de ticket (20 por usuario y hora). La IP real del cliente llega en `X-Cliente-Ip`, firmada con `PROXY_CLAVE` (Pages) = `RESOLVO_PROXY_CLAVE` (Render). El respaldo a `CF-Connecting-IP` en `LimiteDeLogin` asume el borde Cloudflare de Render (rechaza falsificaciones con 403); fuera de Render habría que quitarlo.
- **Sesión:** access token de 15 min en memoria. El bono de refresco es de un solo uso, caduca a los 14 días también en el servidor, se lee con `for update` y las pestañas lo piden de una en una (Web Locks). Un bono reutilizado revoca su familia. `TicketsStore` se vacía al salir o cambiar de usuario.
- **Visibilidad:** un CLIENTE solo ve y comenta sus tickets (`Ticket.visiblePara`; en el listado, `FiltroTickets.autorId`). Sobre un ticket ajeno todo responde 404 con el mismo cuerpo que uno inexistente, y el rol se evalúa después. `GET /api/usuarios` responde 403 a CLIENTE.
- **Listado:** `TicketRepositorio.pagina` filtra, cuenta y pagina en la base, sin comentarios (`TicketEntity.comentarios` es LAZY). El detalle y el indexado los traen con `join fetch`.
- **Cabeceras de la SPA:** `frontend/public/_headers` (CSP sin `script-src`, `frame-ancestors 'none'`, HSTS…) y `security.autoCsp` en `angular.json`, que escribe en cada build la meta CSP con los hashes de los scripts inline. `ng serve` no la aplica. Un script, una fuente o una conexión a otro origen obliga a tocar `_headers`.

## Stack

- Java 21 LTS con Spring Boot 4.2.0 y Spring AI 2.1.0 (ADR-0001, ADR-0014). Gradle wrapper 9.9.4 en `backend/`, un único módulo, paquete base `com.admaal.resolvo`.
- Tests: `backend\gradlew.bat -p backend test` (JUnit 5 + AssertJ + ArchUnit). El tag `full` marca lo que arranca Spring o Docker y queda fuera del bucle rápido.
- Dominio: `backend/src/main/java/com/admaal/resolvo/domain/` (sin Spring, sin JPA, sin Spring AI).
- Casos de uso: `backend/src/main/java/com/admaal/resolvo/application/` (solo `domain` y sus puertos).
- Adapters: `backend/src/main/java/com/admaal/resolvo/infrastructure/` (JPA, JDBC y pgvector, Flyway, JWT, HTTP y `ai/` con Spring AI).
- Lint de pureza: ArchUnit, en `backend/src/test/java/com/admaal/resolvo/architecture/`.
- Frontend: Angular 22.3 standalone, con controles nativos y estilos propios (sin Angular Material ni CDK), y Vitest, en `frontend/`. El access token vive en un campo de `AuthService`. El panel de sugerencias solo se pinta a AGENTE y ADMIN; `/metricas` es solo de ADMIN (`soloAdmin`).
- Guía web: el plugin `modern-web-guidance@googlechrome` (configuración local de Claude Code). This project's Baseline target is Baseline Widely available. Antes de tocar CSS, HTML o formularios: `npx modern-web-guidance@latest search "<tema>"` y `retrieve <id>`; `legacy-scan frontend/src` busca patrones antiguos. Lo visual lo decide [docs/design.md](docs/design.md); los tokens viven en `frontend/src/styles/`.

## Principios no negociables

Cada principio tiene una comprobación mecánica. Un principio sin comprobación no es una regla.

- El dominio no importa Spring, JPA, Hibernate ni Spring AI, ni depende de `application`, `infrastructure` o `bootstrap`. Comprobación: `DomainPurityTest.elDominioNoDependeDeSpringJpaNiSpringAi` (ADR-0002).
- `application` no importa `infrastructure`, `bootstrap`, Spring ni JPA. Comprobación: `ApplicationBoundaryTest.laAplicacionSoloDependeDelDominio` (ADR-0002).
- Toda clase nueva de `domain` o `application` nace con test, y PIT la cubre al 80 %. Comprobación: gate `mutation` en `scripts/gates.ps1 ci`.
- Ningún test se debilita para pasar: ni `skip`, ni assertions fuera, ni umbrales rebajados.

## Valla

1. **Pureza de dominio:** los dos tests de ArchUnit de arriba. Falla en el gate, no en la review.
2. **TDD:** test primero en dominio, dinero, permisos y bugs; en interfaz e integraciones puede ir después, en el mismo PR. El test siempre tiene que fallar sin el código nuevo. En cada PR, `gates.ps1 verify` reproduce el RED en CI: vuelve la producción del diff a la base y exige que sus tests fallen (salvo rutas exentas, etiqueta `sin-red` o PRs de `dependabot[bot]`).
3. **Mutation testing** solo de `domain` y `application`, umbral 80 %, `failWhenNoMutations` activo: `backend\gradlew.bat -p backend pitest`. Como PIT 1.30+ no incluye historial incremental gratuito, `$MutationInFull = $false` en `scripts/gates.config.ps1`: `full` (`stop`) omite la mutación y `ci` la corre completa.
4. **Hooks** (PowerShell, `$ErrorActionPreference = "Continue"`): la lógica común vive en `.valla/hooks/` y el adaptador de Antigravity en `.agents/` (versionados). `.cursor/`, `.claude/` y `CLAUDE.md` quedan locales y sin versionar.
   - `postToolUse` (`write_file`/`edit_file`): `scripts/gates.ps1 fast <ruta>`, que elige los tests por ruta. Techo: 30 s. Las rutas `infrastructure/` van con `-Pfast` (sin Docker); las de `frontend/` lanzan `npm test`.
   - `stop`: si hay cambios o un commit sin comprobar, `scripts/gates.ps1 full` (sin PIT), con candado en `.valla/hooks/gauntlet.lock`. Techo: 300 s.
   - El guard que bloquea comandos destructivos es global, de la instalación de `admaal-kit` en cada equipo: el repo no lo lleva.
   - Duración de cada gate en `.valla/hooks/gate-timings.log` (ignorado).
5. **CI** ([ci.yml](.github/workflows/ci.yml)): `scripts/gates.ps1 ci` (con caché de Gradle) + `scripts/gates.ps1 verify` en PRs y, en paralelo, Vitest, `scripts/gates.tests.ps1` en pwsh sobre Linux y el E2E ([e2e.yml](.github/workflows/e2e.yml)). El job agregador `Gate obligatorio` exige los cuatro (enmienda de ADR-0010). Permisos `contents: read`, actions fijadas por SHA y [dependabot.yml](.github/dependabot.yml) cada lunes.
6. **Rama `main`:** el repo es público (`github.com/Admaal/Resolvo`) y tiene un ruleset que exige `Gate obligatorio` y prohíbe force push y borrado, sin bypass. Los cambios llegan por rama y PR (`gh pr create`, `gh pr merge --merge`).

### Presupuestos de feedback

- **Bucle rápido** (ruta de arquitectura, lint más tests): **1,8 s en caliente**, unos 7 s en frío.
- **Gate `full` en frío (sin PIT):** unos **150 s** de tests (medido el 2026-12-11; los ~51 s de PIT corren solo en `ci`), con techo de 300 s. Vigilar si los tests `full` crecen; limitan Hikari a 3 conexiones.
- **Frontend** (`ng test`): unos 5 s.

Repetir la medición: `powershell -NoProfile -File scripts/medir-bucle.ps1`. Las cifras de cada medición, en la bitácora.

## Comandos

- Rápido: `powershell -NoProfile -File scripts/gates.ps1 fast backend/src/main/java/com/admaal/resolvo/domain/Ticket.java`
- Completo local (sin PIT): `powershell -NoProfile -File scripts/gates.ps1 full`
- CI completo (con PIT): `powershell -NoProfile -File scripts/gates.ps1 ci`
- Verificación antes del merge: `powershell -NoProfile -File scripts/gates.ps1 verify`
- Config de la valla del proyecto: `scripts/gates.config.ps1` (el motor `scripts/gates.ps1` viene de `admaal-kit`)
- Tests del backend desde la raíz: `backend\gradlew.bat -p backend test` (Windows) o `bash backend/gradlew -p backend test`
- Mutación: `backend\gradlew.bat -p backend pitest`
- SPA: `cd frontend && npm start` (proxy a `http://localhost:8080`). La API local necesita `RESOLVO_JWT_SECRET` de al menos 32 bytes y Postgres.
- E2E en local: API en :8080 y `cd frontend && npm run e2e`.

## Riesgos abiertos

**Pendiente a mano**
- **Health check en Render:** poner `/api/salud` en Settings, Health Checks (el MCP no puede). Sin él, el borde de Render da 502 pasajeros durante el cambio de instancia.
- **La demo en móvil:** sin comprobar a mano, solo con tests.

**Despliegue y operación**
- **Cloudflare Pages no está conectado a Git.** Cada merge a `main` despliega la API en Render, aunque solo cambie documentación; la SPA la sube [despliegue.yml](.github/workflows/despliegue.yml) cuando cambia `frontend/` o el propio workflow. La API de Cloudflare ha fallado alguna vez con `code: 10500`: se relanza el run. A mano, desde `frontend/`: `npm run build && npx wrangler pages deploy --project-name resolvo --branch main`, con `wrangler login`.
- **Arranque en Render:** unos 35-40 s con Spring AI, más lo que tarde el contenedor en despertar. Lo cubre el aviso de la SPA. Con Spring Boot 4.2 no cambia (ADR-0014).
- **Chunks perdidos:** una pestaña abierta con el despliegue anterior pide chunks que ya no existen. La SPA recarga una vez (`core/recarga-chunks.ts`).
- **Eventos con Render dormido:** el procesador solo corre dentro de la API, así que los eventos pendientes esperan al siguiente arranque. Es un riesgo aceptado. Una fila `FALLIDO` se reactiva cada hora, hasta tres rondas. Revertir el código con eventos `COMENTARIO_MODERADO` pendientes rompería la lectura por tipo desconocido.
- **Cuotas:** Neon Free (el periodo se reinicia el día 1), Render Free con una instancia y Gemini en el nivel gratuito del proyecto `Proptech` de AI Studio, compartido si ese proyecto se usa para otra cosa.

**IA**
- **Latencia:** el p95 de los evals va de 1,5 a 12,7 s según el modelo que elija el sondeo, con umbral de 15 s (ADR-0011). El nivel de razonamiento es configurable (`RESOLVO_GEMINI_RAZONAMIENTO`), pero se deja el del modelo.
- **Modelos:** Google los retira y los satura. La lista con respaldo (`RESOLVO_GEMINI_MODELOS`) se sondea al arrancar, y el log de Render dice cuál responde.
- **Umbral del RAG:** `resolvo.rag.distancia-maxima` = 0,29, y `application.yml` es la única fuente del valor.
  - El margen es estrecho: la recomendada sería 0,310 y la consulta sin respuesta más cercana está en 0,315.
  - El caso r25 se queda a 0,291, sin citas.
- **Búsqueda exacta por organización, sin HNSW** (ADR-0007): vale para cientos o pocos miles de fragmentos por organización. Si crece, particionar o usar `hnsw.iterative_scan` (sin comprobar en Neon).
- **Tarifas:** se anota el modelo que dice la respuesta, y un nombre con versión paga la tarifa de su modelo.
  - Un alias `*-latest` sin modelo en la respuesta queda sin tarifa.
  - Cada tarifa tiene fecha `desde`, y una subida nueva se añade como otra entrada.
  - La subida de `gemini-3.8-flash` y `gemini-3.6-flash` del 2027-01-01 ya está cargada.
- **Datos personales** (ADR-0013): `fragmento.texto` se guarda enmascarado. El enmascarado tapa como teléfono cualquier número de 9 cifras que empiece por 6 a 9.

**Tests**
- El E2E (Playwright, cuatro flujos contra la pila real) tarda unos 4 min en CI, casi todo preparación. Construir la API e instalar Chromium se reintentan hasta tres veces. El resto de flujos se comprueba a mano.
