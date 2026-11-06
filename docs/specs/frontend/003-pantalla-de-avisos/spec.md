---
estado: implementada    # borrador | aprobada | implementada
modulo: frontend        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF14]              # notificaciones por canales configurables: la app y el correo
autor: Jose Javier
fecha: 2026-10-31
---

# 003 · Pantalla de avisos

Issue: #130

## Objetivo

Los avisos de la app (spec `lifecycle/003`) y el correo (spec `lifecycle/005`) ya existen en la API, pero no hay ninguna pantalla para verlos. El ciudadano no se entera de que su incidencia ha cambiado ni de que le piden información, y nadie puede activar el correo.

Esta spec sustituye el hueco "En construcción" de `/notifications` (de P3, spec `frontend/001`) por la pantalla de avisos: la lista del usuario, marcar como leído al abrir uno, ir a su incidencia y, al final, el conmutador del correo.

## Alcance

- Incluye: en `frontend/src/features/lifecycle/notifications/`,
  - La lista de avisos del usuario, en el orden de la API, con paginación por cursor ("Cargar más").
  - Abrir un aviso: se marca como leído y se va al detalle de su incidencia.
  - Estados cargando, vacío y error.
  - El conmutador "Recibir también por correo" (`emailEnabled`).
  - La pantalla en la ruta `/notifications` de `frontend/src/app/routes.tsx`.
- Fuera de alcance:
  - Contador de no leídos e insignia en la campana: la API no lo da (deuda D-F2).
  - Notificaciones en tiempo real (deuda D-F2).
  - Cambios en el backend.

## Ruta

| Ruta | Pantalla | Roles | Dueño |
|---|---|---|---|
| `/notifications` | Avisos | todos | P3 (esta spec) |

Ya está en `frontend/src/app/access.ts` y en la barra inferior ("Avisos"). Esta spec solo cambia su pantalla en `routes.tsx`.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test (Vitest + Testing Library, con la API simulada con MSW).

1. Dado un usuario con avisos, cuando abre la pantalla, entonces la lista sale en el orden que devuelve la API, con el texto del aviso y `relativeTime(createdAt)`, y leída y no leída se distinguen con texto ("Sin leer") además del punto.
2. Dado un aviso de la lista, cuando el usuario lo toca, entonces se marca como leído (`:read`) y se navega a `/incidents/{incidentId}`. Dado que marcar falla, cuando lo toca, entonces se navega igualmente.
3. Dado una lista con más páginas, cuando el usuario pulsa "Cargar más", entonces se pide la página siguiente con `nextPageToken`, hasta que no haya más.
4. Dado un usuario sin avisos, cuando abre la pantalla, entonces sale el estado vacío ("No tienes avisos") en una región `aria-live`. Dado un error de la API, cuando se cargan los avisos, entonces se muestra por `code` con `messageFor` en un aviso con `role="alert"`. Dado que el backend rechaza el cursor, cuando se piden más, entonces se ofrece "Volver a cargar".
5. Dado un usuario con avisos sin leer, cuando mira la barra inferior, entonces la campana no lleva insignia: no hay contador global de no leídos.
6. Dado la pantalla de avisos, cuando el usuario la abre, entonces al final tiene un conmutador mínimo "Recibir también por correo" que lee y guarda `emailEnabled` con `GET`/`PUT /api/v1/notification-preferences`. Dado que el `PUT` falla, cuando el usuario cambia el conmutador, entonces vuelve a su valor y se muestra el error.
7. Dado los componentes de esta spec, cuando se ejecutan sus tests de Vitest + Testing Library + MSW, entonces cubren la lista, la paginación, marcar como leído, el vacío, el error y el conmutador.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/notifications?pageSize=&pageToken=` | Cualquier usuario autenticado (solo los suyos) | `pageSize` de 1 a 100, 20 por defecto; `pageToken` opcional | 200 `{ items: NotificationResponse[], nextPageToken }`: mis avisos, del más reciente al más antiguo; `nextPageToken` nulo en la última página | 401; 422 `VALIDATION_ERROR` (`pageSize` fuera de rango); 400 `INVALID_PAGE_TOKEN` |
| POST | `/api/v1/notifications/{id}:read` | Cualquier usuario autenticado (solo los suyos) | Sin cuerpo | 200 `NotificationResponse`: marca uno como leído. Es idempotente | 401; 404 `NOTIFICATION_NOT_FOUND` (ajeno o inexistente) |
| GET | `/api/v1/notification-preferences` | Cualquier usuario autenticado (solo la suya) | Sin cuerpo | 200 `{ emailEnabled }`, `false` si nunca se cambió | 401 |
| PUT | `/api/v1/notification-preferences` | Cualquier usuario autenticado (solo la suya) | `{ emailEnabled }` obligatorio | 200 con el mismo cuerpo | 401; 422 `VALIDATION_ERROR` |

`NotificationResponse` es `{ id, incidentId, message, read, createdAt }`, y `message` ya viene redactado. Ninguno de estos endpoints pide rol: cada usuario ve solo lo suyo. Sin cambios en `docs/api/openapi.json`.

## Decisiones de diseño

1. **Cada aviso es un enlace a `/incidents/{incidentId}`.** Al tocarlo se marca como leído (`:read`) sin esperar la respuesta, y se navega aunque falle. `:read` es idempotente, y al volver la lista se pide de nuevo.
2. **Leído y sin leer, con texto.** Sin leer: fondo tintado, texto en negrita, punto relleno y "Sin leer · hace 8 min". Leído: punto hueco y solo la fecha (maqueta 10). El punto acompaña al texto, no lo sustituye.
3. **"Cargar más"** pide la página siguiente con `nextPageToken` y la añade al final. Desaparece cuando no hay cursor.
4. **Estados y errores:**
   - cargando: "Cargando avisos…";
   - vacío: "No tienes avisos";
   - error al cargar: aviso por `code` con `messageFor` y "Reintentar";
   - error al cargar más: aviso por `code`, conservando la lista.

   Los textos de estado (cargando y vacío) van en una región `aria-live` que está siempre en la página. Los errores se muestran con un aviso con `role="alert"`, que el lector de pantalla ya anuncia. Texto propio: `INVALID_PAGE_TOKEN` → "No se han podido cargar más avisos.", con el botón "Volver a cargar", que carga la lista otra vez desde el principio.
5. **Sin contador de no leídos:** la campana no lleva insignia, porque la API no da el recuento (deuda D-F2).
6. **Conmutador del correo**, mínimo y al final de la pantalla (RF14, ADR-0013):
   - es un interruptor (`role="switch"`) con la etiqueta "Recibir también por correo";
   - se lee al abrir y se guarda al cambiarlo;
   - mientras carga o se envía, está deshabilitado;
   - si el `PUT` falla, vuelve a su valor y se muestra el error;
   - si no se puede leer la preferencia, se muestra el error en su lugar.

## Eventos (ADR-0004)

- Publica: ninguno en el cliente.
- Consume: ninguno.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

- **Base del frontend (P1):** solo cambia la línea de `/notifications` en `frontend/src/app/routes.tsx` (el hueco de P3). No se toca `ui/` ni `lib/`.
- **P5 (detalle):** cada aviso lleva a `/incidents/{incidentId}`, su ruta.
- **Backend:** ninguno.

## Supuestos

1. `[CONFIRMADO]` El contrato de arriba es el del backend en develop (`NotificationController`, `NotificationService`, `NotificationPreferenceController` y `shared.CursorPage`).
2. `[CONFIRMADO]` `:read` es idempotente: marcar dos veces responde igual.
3. `[CONFIRMADO]` La API no da el número de avisos sin leer.
4. `[CONFIRMADO]` `/notifications` y `/incidents/:id` son rutas de todos los roles (`frontend/src/app/access.ts`).

## Deuda técnica

Se registra en `docs/specs/frontend/deuda-tecnica.md`.

| ID | Decisión | Revisar cuando | Se resuelve con |
|---|---|---|---|
| D-F2 | Sin contador de no leídos en la campana y sin avisos en tiempo real: la pantalla se actualiza al abrirla | El personal o los ciudadanos echen de menos saber si tienen avisos sin entrar | Un recuento de no leídos en la API (`GET /api/v1/notifications/unread-count`, por ejemplo) y, si hace falta, una consulta periódica |

## Preguntas abiertas

Ninguna.
