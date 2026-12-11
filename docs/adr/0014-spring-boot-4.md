# ADR-0014: Spring Boot 4.2 y Spring AI 2.1

- Fecha: 2026-12-11
- Estado: aceptada
- Actualiza la versión de ADR-0001 y la de ADR-0006. El resto de esas decisiones sigue vigente.

## Contexto

El soporte gratuito de Spring Boot 3.5 acabó el 2026-06-30: desde entonces no recibe parches de seguridad públicos. El de la 4.2 llega al 2027-12-31. Spring AI 2.1 está construido sobre Boot 4.2 y la 1.1 sobre la 3.5, así que no se puede subir uno sin el otro. ADR-0001 fijaba la 3.5.16 «dentro del plan»; el plan (fases 0 a 6) ya está cerrado.

## Opciones

1. **Boot 4.2.0 y Spring AI 2.1.0 en un solo PR** — a favor: un único estado intermedio que revisar y un solo despliegue. En contra: cambian a la vez Framework, Security, Hibernate, Flyway, Jackson, Testcontainers y JUnit.
2. **Pasar antes por la 4.0** — a favor: saltos más pequeños. En contra: se repite la verificación completa (Docker, evals, base existente) en cada parada.
3. **Quedarse en la 3.5 con soporte comercial** — a favor: nada que migrar. En contra: de pago, y el proyecto cuesta 0 €.

## Decisión

La opción 1, sin cambiar el comportamiento: mismo contrato HTTP, mismas llamadas a Gemini y mismo esquema. Java 21 se queda; Gradle subió aparte, a la 9.9.3 (PR #79).

Se usan los starters nuevos (`webmvc`, `security-oauth2-resource-server`, `flyway` y los de test de `webmvc` y `security`), no los «classic» ni `spring-boot-jackson2`: son puentes que Spring ya anuncia como temporales.

Varias cosas compilaban y cambiaban el comportamiento sin avisar. Cada una tiene su test:

| Cambio | Qué pasaba | Arreglo | Test |
| --- | --- | --- | --- |
| Spring AI 2 usa las opciones de la petición tal cual, sin mezclarlas con las configuradas | La temperatura pasaba de 0,2 a 0,7 | `LlamadaAGemini.opciones` parte de `chat.getOptions()` | `LlamadorGeminiTest.cadaLlamadaConservaLaTemperaturaConfigurada` |
| `spring.ai.retry.max-attempts` cuenta reintentos, no intentos | Tres intentos en vez de dos ante un fallo transitorio | `max-attempts: 1` | `PerfilGeminiTest.unFalloTransitorioSeIntentaDosVecesEnTotal` |
| Jackson 3 rechaza primitivos ausentes y texto detrás del JSON | Un comentario sin `interno` daba 422 y una respuesta de Gemini con texto detrás, 503 | `spring.jackson.use-jackson2-defaults: true` | `TicketHttpTest.unComentarioSinInternoEsPublico`, `PerfilGeminiTest.elMapperDeLaAplicacionToleraContenidoDetrasDelJson` |
| `JsonNode.asString()` lanza una excepción con un nodo que no es escalar | Una cita mal formada tumbaba la sugerencia entera | Se comprueba `isString()` y se descarta la cita | `RedactorSpringAiTest.ignoraLasCitasQueNoSonTexto` |
| Spring Security 7 publica `/.well-known/oauth-protected-resource` sin token y lo anuncia en `WWW-Authenticate` | Un endpoint público nuevo, que además declaraba soporte de certificados mTLS | `FiltroHttp` quita el filtro y vacía el anuncio | `SaludHttpTest.losMetadatosOauthNoSePublican`, `.unTokenInvalidoNoAnunciaMetadatosOauth` |

## Consecuencias

- `WWW-Authenticate` lleva ahora `resource_metadata=""` cuando el token es inválido. Security 7.2 no deja omitir el parámetro, solo vaciarlo. Es la única diferencia observada en las respuestas de la API.
- Spring Security no ofrece un interruptor para ese endpoint, así que se quita su filtro de la cadena ya construida. Si una versión futura cambia esa lista, la API no arranca o falla el test.
- Jackson sigue con los valores por defecto de la 2. Adoptar los de la 3 es un cambio de contrato y va aparte.
- No hay migraciones nuevas. Flyway 12 valida V1 a V15 sobre una base migrada por la versión anterior, y la imagen anterior vuelve a arrancar sobre esa base: la marcha atrás es revertir el PR.
- Arranque medido en Docker local el 2026-12-11, con 512 MB y perfil `gemini` (media de tres arranques alternos). Con 0,1 CPU, lo que da Render Free, la imagen anterior reproduce los 35-40 s de producción:

  | Imagen | 0,1 CPU | 0,5 CPU | Memoria | Clases servidas por CDS |
  | --- | --- | --- | --- | --- |
  | Boot 3.5.16 | 36,0 s | 6,0 s | 184 MiB | 96 % |
  | Boot 4.2.0 | 37,1 s | 6,3 s | 203 MiB | 96 % |

  En Render, el mismo día: 35,2 y 36,0 s en los dos primeros arranques con la 4.2.0, frente a 35,5-44,1 s en los trece anteriores con la 3.5.16. No se nota el segundo de más.
- Spring Boot 4.2 pide Java 17 como mínimo; subir de Java 21 es otra decisión.
