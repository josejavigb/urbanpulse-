---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF14]              # notificaciones por canales configurables
autor: Jose Javier
fecha: 2026-11-27
---

# 009 · Número de avisos sin leer

Issue: #209

## Objetivo

La API no dice cuántos avisos tiene alguien sin leer. Solo se puede saber recorriendo todas las páginas del listado, y contar solo la página que se ve oculta los de las demás. Esta spec añade ese número para que el cliente lo muestre en la campana (spec `frontend/010`).

## Alcance

- Incluye: `GET /api/v1/notifications/unread-count`, que devuelve cuántos avisos del usuario actual no están leídos.
- Fuera de alcance:
  - El número en el cliente (spec `frontend/010`).
  - Avisos en tiempo real (WebSockets, consultas periódicas).
  - Índices nuevos: el recuento usa el índice que ya existe; uno nuevo solo se añade si una medición lo justifica (decisión 2).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado un usuario con 3 avisos sin leer y 2 leídos, cuando pide `unread-count`, entonces recibe `{ "unreadCount": 3 }`.
2. Dado un usuario sin avisos, o con todos leídos, cuando pide `unread-count`, entonces recibe `{ "unreadCount": 0 }`.
3. Dado dos usuarios con avisos, cuando cada uno pide `unread-count`, entonces cada uno recibe solo el número de los suyos.
4. Dado un usuario con 3 avisos sin leer, cuando marca uno como leído (`:read`) y vuelve a pedir el número, entonces recibe 2. Si marca el mismo otra vez, sigue en 2.
5. Dado una petición sin token o con un token no válido, cuando pide `unread-count`, entonces recibe 401 en ProblemDetail.
6. Dado el contrato, cuando se ejecuta `OpenApiContractTest`, entonces `docs/api/openapi.json` incluye el endpoint nuevo.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/notifications/unread-count` | Cualquier usuario autenticado (solo los suyos) | Sin parámetros | 200 `UnreadNotificationCountResponse` | 401 `UNAUTHENTICATED`, `INVALID_TOKEN` |

```java
record UnreadNotificationCountResponse(long unreadCount) {}
```

Cambio compatible del contrato: solo se añade un endpoint.

## Decisiones de diseño

1. **Un endpoint propio y no un campo en el listado.** Añadir `unreadCount` a la respuesta del listado cambiaría el `CursorPage` que comparten todos los listados de la API. Además, la barra de navegación tendría que pedir una página de avisos en cada pantalla solo para enseñar un número. El recurso propio es una lectura pequeña y separada.
2. **Sin índice nuevo.** El índice `notifications_recipient_created_idx` empieza por `recipient_id`, así que el recuento solo recorre los avisos de esa persona. Cada índice nuevo hace más lenta cada escritura, y aquí se escribe a menudo: un aviso por cambio de estado y una actualización por cada lectura. Si al medir con la carga de datos el recuento no cumple su SLO, se añade un índice parcial `(recipient_id) where read = false` con la medición que lo justifique.
3. **El servidor es la única fuente del número.** No hay contadores guardados aparte que puedan desincronizarse: el número sale de la tabla en cada petición. Así coincide con el listado, aunque se recargue o haya dos sesiones abiertas.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Ninguno. Solo se añade una consulta: `countByRecipientIdAndReadFalse(Long recipientId)` en `NotificationRepository`.

## Impacto en otros módulos

Ninguno. El usuario lo da `CurrentUserService` (identity), como en el resto de endpoints de avisos.

## Supuestos

1. `[CONFIRMADO]` Los avisos guardan `recipient_id` y `read` (`V202610291000__lifecycle_create_notifications.sql`).
2. `[CONFIRMADO]` `:read` es idempotente y solo deja marcar avisos propios (spec `lifecycle/003`).
3. `[CONFIRMADO]` Existe el índice `(recipient_id, created_at desc, id desc)`.

## Preguntas abiertas

Ninguna.
