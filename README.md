# Resolvo

[![CI](https://github.com/Admaal/Resolvo/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/Admaal/Resolvo/actions/workflows/ci.yml)

[English version](README.en.md)

Helpdesk B2B multi-tenant para equipos de soporte, hecho en solitario como proyecto de portfolio: la demo pública usa datos ficticios. El producto está en [docs/producto.md](docs/producto.md) y las decisiones técnicas en [docs/adr/](docs/adr/).

**Demo:** https://resolvo-6lc.pages.dev (entra con un clic como Cliente, Agente o Admin)

**En 30 segundos:**

- **IA verificable, no decorativa.** RAG con citas y aprobación humana, y evals contra el modelo real en CI: prioridad exacta 96,9 %, categoría 100 %, recall@5 100 %.
- **Multi-tenant seguro.** Aislamiento por organización, defensa frente a prompt injection, datos personales enmascarados antes de llegar al modelo, límites de uso y presupuesto diario de IA.
- **Arquitectura comprobada por máquina.** Hexagonal con ArchUnit, mutation testing con PIT (mínimo 80 %, medido por encima del 95 %), Testcontainers contra Postgres real y `main` protegido por CI.

![Bandeja agrupada por SLA y detalle del ticket, como Agente](docs/img/bandeja.jpg)

| Portada | Asistente con cita de la fuente |
| --- | --- |
| ![Portada con los accesos de demo](docs/img/portada.jpg) | ![Clasificación y borrador sugeridos por la IA, con la fuente citada y aprobación humana](docs/img/asistente.jpg) |

## Qué hace

Un cliente abre un ticket; el equipo lo gestiona con SLA, estados y comentarios (públicos o internos). Cada organización solo ve lo suyo, y dentro de ella un cliente solo ve y comenta sus propios tickets: pedir un recurso ajeno da 404, igual que uno inexistente, sin delatar que existe. La bandeja se agrupa por urgencia de SLA, se navega con `J`/`K` y los tickets se abren por su código (`/tickets/RS-3`). Un agente puede ocultar un comentario con motivo (spam, ofensivo, otro) y solo un admin lo restaura; nada se borra. La sesión se renueva sola cuando caduca el token de 15 minutos. La IA ayuda, pero nunca decide sola:

- **Sugerencia de respuesta con citas (RAG).** Busca en los artículos de ayuda y los tickets resueltos de la propia organización (pgvector, búsqueda exacta) y redacta un borrador que cita sus fuentes. Un agente lo edita y lo aprueba; hasta entonces no sale nada al cliente.
- **Clasificación sugerida.** Propone categoría y prioridad; la persona la corrige y la aplica (recalcula el SLA) o la descarta.
- **Evals contra el modelo real en CI.** Un workflow aparte mide acierto de prioridad y categoría, recall del RAG, citas, tokens y latencia con umbrales versionados ([ADR-0011](docs/adr/0011-evals.md)). Última corrida registrada: prioridad exacta 96,9 %, categoría 100 %, recall@5 100 %.
- **Outbox y métricas.** Resolver o reabrir un ticket escribe un evento en la misma transacción y un procesador idempotente indexa o borra sus fragmentos ([ADR-0008](docs/adr/0008-eventos.md)). `GET /api/metricas/ia` (ADMIN) resume llamadas, tokens, p50/p95 y coste a precio de lista ([ADR-0012](docs/adr/0012-metricas-ia.md)).

## Seguridad de la IA

Todo lo que llega al modelo viene de un tercero, así que se trata como dato hostil ([ADR-0013](docs/adr/0013-seguridad-ia.md)):

- **Prompt injection.** El texto del cliente y cada fuente del RAG van entre delimitadores (`<ticket>`, `<fuente id="…">`) que el propio texto no puede cerrar ni reabrir; el prompt dice que lo de dentro son datos, no órdenes. Además, el modelo solo puede citar fuentes que el servidor recuperó, la categoría debe existir en el catálogo y el borrador se recorta a 4000 caracteres.
- **Datos personales.** Emails, teléfonos, DNI/NIE (con su letra de control), IBAN y tarjetas (con Luhn) se sustituyen por marcadores antes de enviar nada a Gemini, tanto al redactar y clasificar como al calcular embeddings.
- **Límites de uso.** Máximo 10 peticiones de IA por usuario y minuto, y 5 intentos de login por (email, cliente) en 15 minutos, con `429` y `Retry-After`. El bloqueo de cuenta se retiró porque, con cuentas de demo públicas, cualquiera podía dejar a todos fuera; la IP real del cliente la manda la Pages Function firmada con una clave compartida, porque Cloudflare entrega a Render la IP del Worker, igual para todos.
- **Presupuesto diario.** Cada organización tiene un tope de llamadas y de tokens por día UTC (200 y 300 000 por defecto) comprobado en el servidor y que cuenta las llamadas de chat (sugerir y clasificar), no los embeddings; al superarlo, `429 ia-presupuesto-agotado`. Los límites viven en memoria porque Render Free corre una sola instancia.

## Cómo se construye

Monolito modular hexagonal (Java 21, Spring Boot 4.2, Angular 22): `domain` y `application` no importan Spring ni JPA y lo comprueba ArchUnit en el gate ([ADR-0002](docs/adr/0002-arquitectura.md)). Cada clase nueva de esas capas nace con un test en rojo y PIT exige un 80 % de mutantes muertos (la última medición, por encima del 95 %); los tests de integración corren contra Postgres real con Testcontainers. Hooks y CI llaman al mismo script y `main` solo acepta PRs con el check `Gate obligatorio` en verde ([ADR-0010](docs/adr/0010-tests-y-valla.md), [AGENTS.md](AGENTS.md)). El historial de fases está en [docs/fases.md](docs/fases.md) y la dirección visual en [docs/design.md](docs/design.md).

Límites conocidos, a propósito o pendientes: no hay tests end to end de navegador (la SPA se cubre con tests de componente y comprobaciones a mano en la demo); los límites de uso viven en memoria porque Render Free corre una sola instancia; y la latencia de la IA depende del modelo gratuito de Google (p95 de los evals entre 1,5 y 12,7 s según la corrida).

```mermaid
flowchart LR
  N[Navegador] --> P[Cloudflare Pages<br/>Angular estático]
  P -->|/api/*, mismo origen| F[Pages Function<br/>proxy]
  F --> R[Render Free<br/>API Spring Boot, Docker]
  R --> D[(Neon Postgres<br/>+ pgvector)]
  R -->|perfil gemini| G[Gemini<br/>chat y embeddings]
```

## Entrar a la demo

Organización Acme. Contraseña de los tres usuarios: `demo-resolvo`.

| Usuario | Rol |
| --- | --- |
| `cliente@acme.test` | CLIENTE |
| `agente@acme.test` | AGENTE |
| `admin@acme.test` | ADMIN |

## Aviso: el servidor se duerme

La API corre en el plan gratuito de Render, que la apaga tras 15 minutos sin tráfico. Un único ping cada 5 minutos la mantiene despierta, pero si falla, la primera visita espera mientras la JVM arranca (hasta un minuto). La interfaz lo avisa con «Despertando servidor…» en vez de esconderlo. La base de datos (Neon) se apaga sola y despierta con la siguiente consulta, sin ping.

## Local

Requisitos: Java 21, Node, Docker (Postgres y los tests `full`).

```bash
docker run -d --name resolvo-pg -p 5432:5432 -e POSTGRES_DB=resolvo -e POSTGRES_USER=resolvo -e POSTGRES_PASSWORD=resolvo pgvector/pgvector:pg16
RESOLVO_JWT_SECRET=un-secreto-de-al-menos-32-bytes-xxxxxxxx backend/gradlew -p backend bootRun
cd frontend && npm install && npm start
```

Tests: `powershell -NoProfile -File scripts/gates.ps1 full`. Más comandos en [AGENTS.md](AGENTS.md).

Sin clave de Gemini la app funciona igual y los endpoints de IA responden `503`. Cómo encenderla, la configuración de modelos y el despliegue (Neon, Render y Cloudflare Pages) están en [docs/despliegue.md](docs/despliegue.md).

## Autor

Antonio David, desarrollador backend y cloud. [Portfolio](https://admaal.com) · [LinkedIn](https://linkedin.com/in/admaal)

## Licencia

[PolyForm Noncommercial 1.0.0](LICENSE.md).
