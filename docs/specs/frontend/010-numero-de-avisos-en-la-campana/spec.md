---
estado: implementada    # borrador | aprobada | implementada
modulo: frontend        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF14]
autor: Jose Javier
fecha: 2026-11-27
---

# 010 · Número de avisos sin leer en la campana

La [spec frontend/012](../012-navegacion-superior-y-temas/spec.md) sitúa el contador en `TopNav`, en la cabecera. La lógica de consulta y actualización sigue definida aquí.

Issue: #209

## Objetivo

Quien no entra en "Avisos" no sabe si tiene algo nuevo (deuda D-F2). Con el número que da la API (spec `lifecycle/009`), la campana de la navegación muestra cuántos avisos hay sin leer, en todas las páginas del listado.

## Alcance

- Incluye:
  - En `frontend/src/features/lifecycle/notifications/`: la llamada a `unread-count` y un proveedor que guarda el número y lo vuelve a pedir.
  - En `frontend/src/app/BottomNav.tsx`: el número sobre la campana de "Avisos" para todos los roles.
  - Volver a pedir el número cuando se marca un aviso como leído.
- Fuera de alcance:
  - Avisos en tiempo real o consultas periódicas: el número se actualiza al navegar (decisión 3).
  - Cambios en la pantalla de avisos, salvo pedir el número después de `:read`.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test (Vitest + Testing Library, con la API simulada con MSW).

1. Dado un usuario con 3 avisos sin leer, cuando carga la app, entonces la campana muestra "3" y su enlace se anuncia como "Avisos, 3 sin leer".
2. Dado un usuario sin avisos sin leer, cuando carga la app, entonces la campana no muestra número y el enlace se anuncia solo como "Avisos".
3. Dado un usuario con más de 99 avisos sin leer, cuando carga la app, entonces la campana muestra "99+" y el enlace dice el número real.
4. Dado un usuario con 3 avisos sin leer, cuando abre uno y `:read` responde bien, entonces el número pasa a 2. Si vuelve a abrir el mismo aviso, sigue en 2. Si la respuesta de una petición anterior, como la del cambio de ruta, llega después de la de `:read`, se descarta y sigue en 2. Al recargar la página, sigue en 2.
5. Dado avisos en varias páginas del listado, cuando se carga la app, entonces el número es el total de la API y no el de la página cargada.
6. Dado que falla la petición del número, cuando se carga o se navega, entonces se mantiene el último número conocido, o no se muestra ninguno si aún no se tenía, y no aparece ningún error en la navegación.
7. Dado que se cierra la sesión y entra otra cuenta, cuando carga la navegación, entonces se muestra el número de la cuenta nueva y nunca el de la anterior.
8. Dado un usuario que navega con el teclado, cuando llega a "Avisos", entonces el enlace recibe el foco y su nombre accesible incluye el número.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/notifications/unread-count` | Cualquier usuario autenticado | Sin parámetros | 200 `{ unreadCount }` | 401 |

Lo define la spec `lifecycle/009`. Los tipos salen de `docs/api/openapi.json`, como el resto del cliente.

## Decisiones de diseño

1. **El número siempre lo da la API.** El cliente no resta: después de un `:read` correcto vuelve a pedir el número. Así baja una sola vez aunque se abra el mismo aviso dos veces, y sigue igual al recargar, porque sale de la misma tabla que el listado.
2. **Un proveedor compartido** (`UnreadCountProvider`) que guarda el número de la sesión actual. Lo leen la barra de navegación y la pantalla de avisos, que le pide actualizarse después de `:read`. Al cambiar de usuario se reinicia, para que no se vea el número de otra cuenta. Si se cruzan dos peticiones, solo cuenta la respuesta de la última que se envió y las anteriores se descartan: la última siempre se pidió después del último cambio, así que nunca deja un número viejo (propuesta de Javi en la PR #230).
3. **Se pide al cargar la app y al cambiar de ruta.** No hay consulta periódica: es la opción más sencilla que cumple la #209. Si hiciera falta en tiempo real, sería otra decisión, con su medición.
4. **Accesible y sin depender del color.** El número se ve sobre la campana, con `aria-hidden`. El nombre accesible del enlace es "Avisos, N sin leer", con el número real aunque se vea "99+". Sin avisos sin leer, no hay número.
5. **Un fallo no rompe la navegación.** Si no se puede leer el número, se queda el último conocido sin aviso de error: es información de apoyo, y la pantalla de avisos ya muestra sus propios errores.

## Eventos (ADR-0004)

- Publica: ninguno en el cliente.
- Consume: ninguno.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

- **Base del frontend (P1):** se tocan `frontend/src/app/BottomNav.tsx` (el número en "Avisos"), `frontend/src/app/guards.tsx` (se monta el proveedor donde ya se monta la navegación) y `frontend/src/app/app.css` (el estilo del número). No cambian las rutas ni los permisos. Lo revisa su dueño.
- **Spec `frontend/003`:** su criterio 5 y su decisión 5 ("la campana no lleva insignia") quedan sustituidos por esta spec, y se actualizan en el mismo PR.
- **Deuda D-F2:** se cierra la parte del contador. La de tiempo real sigue abierta.

## Supuestos

1. `[CONFIRMADO]` "Avisos" está en la barra de los cuatro roles (`frontend/src/app/BottomNav.tsx`).
2. `[CONFIRMADO]` La sesión actual se lee con `useSession` (`frontend/src/session/context`).
3. `[CONFIRMADO]` La pantalla de avisos marca como leído sin esperar y navega aunque falle (spec `frontend/003`, decisión 1).

## Deuda técnica

Se actualiza en `docs/specs/frontend/deuda-tecnica.md`.

| ID | Cambio |
|---|---|
| D-F2 | Pasa a cubrir solo los avisos en tiempo real: el contador queda resuelto con esta spec |

## Preguntas abiertas

Ninguna.
