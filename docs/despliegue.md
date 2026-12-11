# Despliegue y configuración

Detalle operativo de la demo pública. El resumen del proyecto está en el [README](../README.md).

## Proxy de mismo origen

La SPA y la API comparten origen gracias al proxy: no hay CORS y la cookie de refresh sigue siendo `HttpOnly`, `SameSite=Lax` y `Path=/api/sesion`.

## IA (opcional)

Sin clave la app funciona igual: las sugerencias y el reindexado responden `503` con `ia-no-configurada`. Para encenderla, una clave de Gemini (free tier) y el perfil `gemini`. El perfil exige la clave: sin ella el arranque falla diciendo qué variable falta; si quieres la IA apagada, no actives el perfil.

```bash
SPRING_PROFILES_ACTIVE=gemini RESOLVO_GEMINI_API_KEY=<tu-clave> RESOLVO_JWT_SECRET=... backend/gradlew -p backend bootRun
```

Al arrancar se indexan en segundo plano los artículos de ayuda y los tickets resueltos; un ADMIN puede forzarlo con `POST /api/conocimiento/reindexar`. La clave solo se lee de la variable de entorno.

**Modelos de redacción.** Google retira o satura modelos concretos. Al arrancar, la app sondea todos los de la lista a la vez, anota en el log cuánto tarda cada uno y pone primero los que responden. En cada petición prueba hasta 3 por ese orden y pasa al siguiente si uno da 404 (retirado), 503 (saturado), cuota agotada o no contesta en 15 s. Un 403 (clave o permisos) no se reintenta con otro modelo. La lista por defecto es `gemini-flash-lite-latest,gemini-3.5-flash-lite,gemini-3.1-flash-lite,gemini-flash-latest,gemini-3.5-flash,gemini-3.8-flash` y se cambia con `RESOLVO_GEMINI_MODELOS` (separados por comas), sin tocar el código. Los embeddings van fijos con `gemini-embedding-001` a 768 dimensiones (ADR-0007).

El log de arranque dice qué modelos responden y en cuánto tiempo (`Gemini sondeo: X responde en N ms`) o, si ninguno, el motivo de cada uno. Es la forma de comprobar la clave y los modelos sin iniciar sesión.

## Neon + Render + Cloudflare Pages

1. **Neon:** proyecto y base de datos. Guarda dos cadenas: la _pooled_ (para la app) y la _directa_ (para migrar).
2. **Render:** Web Service con Docker desde este repo, directorio raíz `backend`, health check `/api/salud`. Variables:

   | Variable | Valor |
   | --- | --- |
   | `RESOLVO_DB_URL` | JDBC del endpoint pooled de Neon, con `sslmode=require` |
   | `RESOLVO_DB_USER` / `RESOLVO_DB_PASSWORD` | credenciales de Neon |
   | `RESOLVO_DB_MIGRATION_URL` / `_USER` / `_PASSWORD` | lo mismo con la conexión directa (Flyway) |
   | `RESOLVO_JWT_SECRET` | secreto generado, al menos 32 bytes |
   | `RESOLVO_COOKIE_SECURE` | opcional: `true` por defecto; `false` solo para servir la API por HTTP fuera de `localhost` |
   | `SPRING_PROFILES_ACTIVE` / `RESOLVO_GEMINI_API_KEY` | `gemini` y la clave; sin ellas la IA queda apagada |
   | `RESOLVO_IA_LLAMADAS_DIA` / `RESOLVO_IA_TOKENS_DIA` | opcionales: presupuesto diario de IA por organización (200 y 300000) |
   | `RESOLVO_PROXY_CLAVE` | clave compartida con la Pages Function (la misma que el secreto `PROXY_CLAVE` de Pages: `npx wrangler pages secret put PROXY_CLAVE --project-name resolvo`); sin ella el límite de login cuenta a todos los clientes como uno |
   | `RESOLVO_LIMITE_IA_POR_MINUTO` / `RESOLVO_LIMITE_LOGIN_FALLOS` | opcionales: peticiones de IA por usuario y minuto (10) y fallos de login por 15 min (5) |
   | `RESOLVO_LIMITE_COMENTARIOS_POR_MINUTO` | opcional: comentarios por usuario y minuto (10) |
   | `RESOLVO_LIMITE_TICKETS_POR_HORA` | opcional: altas de ticket por usuario y hora (20) |
   | `RESOLVO_DEMO_PURGAR_COMENTARIOS` | `true` en la demo pública: borra al arrancar y cada 24 h los comentarios de visitantes de más de 24 h (los de la semilla se conservan) |

3. **Cloudflare Pages:** proyecto `resolvo` de subida directa (no está conectado a Git). El workflow [despliegue.yml](../.github/workflows/despliegue.yml) lo despliega cuando cambia `frontend/` en `main` (o a mano desde Actions); necesita los secretos de GitHub `CLOUDFLARE_API_TOKEN` (permiso Cloudflare Pages: Edit) y `CLOUDFLARE_ACCOUNT_ID`, y sin ellos termina en verde sin desplegar. A mano, desde `frontend/`: `npm run build && npx wrangler pages deploy --project-name resolvo --branch main` (con `--branch main`, o sale como preview). Las Pages Functions de `frontend/functions` van en el mismo despliegue. Variable `API_ORIGIN` = URL del servicio de Render (sin barra final), ya definida en `wrangler.toml`.
4. **Ping:** el workflow [ping.yml](../.github/workflows/ping.yml) de GitHub Actions llama cada 5 minutos a `GET <URL de Render>/api/salud`. Ningún otro servicio en Render: 744 h/mes caben en las 750 h del plan.

Los secretos viven solo en las variables de Render y Pages, nunca en el repositorio.
