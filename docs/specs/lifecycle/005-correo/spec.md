---
estado: borrador        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF14]
autor: Jose Javier
fecha: 2026-10-29
---

# 005 · Notificaciones por correo

Issue: #105 · Depende de la PR #107 (spec 003) y de un método de identity (P1)

## Objetivo

Que el ciudadano pueda recibir también por correo los mismos avisos que ya ve en la app (spec 003), si lo activa. Es el segundo canal de RF14.

## Por qué ampliar RF14 con el correo

RF14 pide notificar "mediante canales configurables". Con la spec 003 hay un solo canal, y quedan dos huecos:

1. **"Canales configurables" se cumple a medias:** hay un canal y no hay nada que configurar. El usuario no puede elegir cómo le llegan los avisos.
2. **El aviso solo llega si el usuario abre la app:** el frontend consulta el listado (spec 003, sin tiempo real). Un ciudadano al que le piden información no se entera hasta que entra, y la incidencia se queda parada en `REPORTED`.

Esta spec cubre los dos con lo mínimo: un segundo canal y una sola preferencia, sí o no. Es un **cambio de alcance**, porque `AGENTS.md` deja hoy el correo fuera de la v1. Por eso necesita que el equipo acepte el ADR-0013 antes del plan.

## Alcance

- Incluye:
  - La preferencia por usuario "recibir también por correo", sí o no, **desactivada por defecto**. Tabla `notification_preferences`.
  - Consultar y cambiar mi preferencia.
  - El envío por correo de cada notificación de la spec 003 cuyo destinatario tiene la preferencia activada.
  - El estado de entrega del correo de cada notificación (`PENDING`, `SENT` o `FAILED`).
  - Mailpit en `docker-compose` para desarrollo y pruebas locales (ADR-0013).
- Fuera de alcance:
  - Reintentos y cola de envío: un solo intento, y si falla queda en `FAILED` (deuda D-L12).
  - Plantillas HTML: el correo es texto plano, con el mismo mensaje de la notificación.
  - Otros canales (push, SMS): ninguno lo pide la v1, y cada uno sería tecnología nueva.
  - Preferencias por tipo de aviso: con una sola preferencia basta para que el canal sea configurable.
  - Verificar la dirección de correo: `identity` no la verifica al registrar, y esta spec la usa tal cual (deuda D-L13).
  - Los cambios en `AGENTS.md`, `.agents/context/domain.md`, `workspace.dsl` y `docs/deployment.md`: se hacen cuando el equipo acepte el ADR-0013 (ver "Impacto en la documentación").
  - Código del frontend.

## Diseño

### Dónde vive cada pieza (ADR-0003)

| Pieza | Paquete | Visibilidad |
|---|---|---|
| `NotificationPreferenceService` (fachada), `NotificationPreferenceResponse` | `lifecycle` (raíz) | Pública |
| `NotificationPreference`, `NotificationPreferenceRepository` | `lifecycle.domain` | Interna |
| `EmailNotificationListener`, el evento interno `NotificationCreated` | `lifecycle.notification` | Interna |
| `NotificationPreferenceController`, `NotificationPreferenceRequest` | `lifecycle.web` | Interna |
| El método que da el correo de un usuario | `identity` (raíz) | Pública, la implementa P1 |

`notification_preferences.user_id` es un `Long` sin clave ajena a `users`, como `recipient_id` en `notifications` (ADR-0003).

### Decisiones de diseño

1. `[PROPUESTA]` **La preferencia vive en `lifecycle`**, en su propia tabla `notification_preferences` (`user_id` único, `email_enabled`), no en `users`. Así no se toca el esquema de `identity`. Sin fila, la preferencia está desactivada.
2. `[PROPUESTA]` **El envío no bloquea ni revierte nada.** El listener de la spec 003 crea la notificación y, si el destinatario tiene el correo activado, la guarda con la entrega en `PENDING` y publica el evento interno `NotificationCreated`. Un segundo listener (`@ApplicationModuleListener`, asíncrono y después del commit) envía el correo y deja la entrega en `SENT` o `FAILED`. Si el envío falla, la notificación en la app y la acción ya confirmada se mantienen.
3. `[PROPUESTA]` **"Leída" y "entregada" son cosas distintas.** `read` sigue como en la spec 003. La columna nueva `email_status` es nula si no se pidió correo, y `PENDING`, `SENT` o `FAILED` si se pidió. La preferencia se mira al crear la notificación: cambiarla después no afecta a las que ya existen.
4. `[PROPUESTA]` **Un solo intento, idempotente.** Si el envío falla, queda en `FAILED` y no se reintenta. Un evento repetido no manda dos correos: si `insertIfAbsent` no inserta (misma `event_key` y destinatario, spec 003, decisión 6), no se publica `NotificationCreated`. El listener de envío solo actúa sobre una notificación en `PENDING`.
5. `[PROPUESTA]` **El texto es el de la notificación.** El cuerpo es el `message` ya redactado, en texto plano. El asunto es fijo: "UrbanPulse: novedades en tu incidencia".

### Permisos

- **Consultar y cambiar la preferencia:** cualquier usuario autenticado, y solo la suya. El usuario sale de `currentUserId()`; sin sesión, 401. No pide ningún rol, igual que "mis notificaciones" (spec 003).
- **Los listeners no usan `CurrentUserService`:** fuera de una petición lanzaría 401 (spec `identity/003`). El destinatario sale de la notificación, y su correo, del método nuevo de `identity`.

### Validación

- `emailEnabled` obligatorio en el `PUT`: si falta o es `null`, 422 `VALIDATION_ERROR`, y no se guarda nada.
- Si `identity` no devuelve un correo para el destinatario, la entrega queda en `FAILED` sin intentar el envío.

### Configuración

Variables de entorno, nunca en el repositorio ni en los logs (ADR-0013): `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` y la dirección del remitente. Con el perfil `dev`, apuntan a Mailpit. Los logs llevan el id de la notificación, no la dirección.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado un usuario con la preferencia activada, cuando se crea una notificación para él (spec 003), entonces se envía un correo a su dirección, con el asunto "UrbanPulse: novedades en tu incidencia" y el mensaje de la notificación como cuerpo, y la entrega queda en `SENT`.
2. Dado un usuario con la preferencia desactivada, o sin preferencia guardada, cuando se crea una notificación para él, entonces no se envía ningún correo y `email_status` queda nulo.
3. Dado que el envío falla, cuando ocurre, entonces la entrega queda en `FAILED`, y la notificación en la app y la acción que la provocó, ya confirmadas, se mantienen.
4. Dado que el mismo evento llega dos veces, cuando se procesa, entonces el correo se envía una sola vez.
5. Dado un usuario autenticado, cuando consulta `GET /api/v1/notification-preferences`, entonces recibe `{ "emailEnabled": false }` si nunca la ha cambiado. Cuando hace `PUT` con `{ "emailEnabled": true }`, recibe 200 con el mismo cuerpo, y el `GET` siguiente lo devuelve. Solo ve y cambia la suya. Sin token, 401. Sin `emailEnabled`, 422 `VALIDATION_ERROR`.
6. Dado un correo en `FAILED`, cuando llega otro evento de la misma incidencia o se reinicia la aplicación, entonces no se vuelve a intentar: el envío de esa notificación se ha intentado una sola vez y sigue en `FAILED`.
7. `ModularityTests` sigue en verde: `lifecycle` solo usa la raíz de `identity`.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/notification-preferences` | Cualquier usuario autenticado (solo la suya) | — | 200 `NotificationPreferenceResponse` | 401 |
| PUT | `/api/v1/notification-preferences` | Cualquier usuario autenticado (solo la suya) | `NotificationPreferenceRequest` | 200 `NotificationPreferenceResponse` | 401, 422 `VALIDATION_ERROR` |

El `PUT` crea la fila si no existe y la cambia si existe. Repetirlo con el mismo valor responde igual.

```java
// lifecycle.web
public record NotificationPreferenceRequest(@NotNull Boolean emailEnabled) {}

// lifecycle (paquete raíz)
public record NotificationPreferenceResponse(boolean emailEnabled) {}
```

## Eventos (ADR-0004)

- Publica: `NotificationCreated(Long notificationId)`, interno de `lifecycle` (`lifecycle.notification`). Solo cuando se inserta una notificación con la entrega en `PENDING`.
- Consume:
  - `NotificationCreated`, con `@ApplicationModuleListener` (asíncrono y después del commit).
  - Los eventos de la spec 003 siguen igual: `IncidentStatusChanged`, `InformationRequested` y `CommentAdded`.

## Datos (ADR-0005)

Dos migraciones nuevas de `lifecycle`:

- `V<yyyyMMddHHmm>__lifecycle_create_notification_preferences.sql`:

| Columna | Tipo | Restricciones |
|---|---|---|
| `id` | `bigint generated by default as identity` | PK |
| `user_id` | `bigint` | no nula, única (sin FK, ADR-0003) |
| `email_enabled` | `boolean` | no nula, `false` por defecto |
| `updated_at` | `timestamp(6) with time zone` | no nula |

- `V<yyyyMMddHHmm>__lifecycle_add_notification_email_status.sql`: columna `email_status varchar(10)` en `notifications`, nula, con `check (email_status in ('PENDING', 'SENT', 'FAILED'))`. Las notificaciones que ya existen quedan con `null`.

## Impacto en otros módulos

- **P1 (identity):** un método público en la raíz que devuelva el correo de un usuario por id. Se propone `Optional<String> emailOf(Long userId)`, con el estilo de `CatalogService.departmentOf`: vacío si el usuario no existe o el id es `null`. Puede ir en una fachada nueva, `UserDirectory`, porque `CatalogService` es del catálogo y `CurrentUserService`, del usuario de la petición. **Lo decide, lo implementa y lo revisa su dueño, Nacho.** No lee el usuario actual: se llama desde un listener.
- **lifecycle (spec 003, #107):** el listener que crea las notificaciones mira la preferencia y publica `NotificationCreated`. `NotificationResponse` no cambia.
- **Infraestructura:** `spring-boot-starter-mail` en `pom.xml` y Mailpit en `docker-compose.yml` (ADR-0013).
- **Frontend:** el contrato de arriba, para un interruptor "Recibir también por correo".

## Impacto en la documentación

Tareas para cuando el equipo acepte el ADR-0013. **No se hacen en esta spec:**

- `AGENTS.md`: quitar el correo de "Fuera de la v1".
- `.agents/context/domain.md`: RF14 con dos canales, la app y el correo.
- `docs/architecture/workspace.dsl`: quitar el tag `Futuro` del servicio de correo y de sus relaciones.
- `docs/deployment.md`: Mailpit (puerto SMTP y la interfaz web) y las variables de entorno del correo.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

1. `[CONFIRMADO]` RF14 pide "canales configurables", y hoy solo existe la app (spec 003).
2. `[CONFIRMADO]` `AGENTS.md` deja hoy el correo fuera de la v1: esta spec es un cambio de alcance.
3. `[CONFIRMADO]` La fachada de `identity` no tiene ningún método que dé el correo de un usuario. Solo lo tienen clases internas (`identity.domain.User`).
4. `[INFERIDO]` Con la preferencia desactivada por defecto, nadie recibe correos que no ha pedido.
5. `[INFERIDO]` "Estado de entrega" de RF14 es, para el correo, `PENDING`, `SENT` o `FAILED`. En la app sigue siendo leída o no leída (spec 003).
6. `[PENDIENTE]` El equipo acepta el cambio de alcance y el ADR-0013 (pregunta a).
7. `[PENDIENTE]` Nombre y fachada del método de `identity` (pregunta b).

## Deuda técnica que introduce esta spec

Se registra en `docs/specs/lifecycle/deuda-tecnica.md` cuando se construya.

| ID | Decisión | Revisar cuando | Se resuelve con |
|---|---|---|---|
| D-L12 | Un solo intento de envío, sin reintentos ni cola: un correo en `FAILED` no se reenvía | Los correos en `FAILED` dejen de ser casos aislados | Reintentos con un límite, sin cola (ADR-0013) |
| D-L13 | Se envía a la dirección del registro sin verificarla | P1 verifique el correo al registrar | Un método de `identity` que diga si el correo está verificado |

## Preguntas abiertas

- **(a) `[ALCANCE]`** ¿Acepta el equipo el cambio de alcance (correo dentro de la v1) y el ADR-0013? Sin eso, esta spec no pasa a plan.
- **(b) `[P1]`** ¿Cómo se llama el método de `identity` y en qué fachada va? Se propone `UserDirectory.emailOf(Long userId)`. Lo decide Nacho.
- **(c) `[DISEÑO]`** ¿La preferencia vive en `lifecycle` (decisión 1) o en `identity`, junto al usuario? En `identity` evitaría una tabla, pero obligaría a P1 a cambiar `users` y a exponer otro método.
- **(d) `[CONTRATO]`** ¿Expone `NotificationResponse` el estado de entrega del correo? Esta spec no lo expone, para no cambiar el contrato de la spec 003.
