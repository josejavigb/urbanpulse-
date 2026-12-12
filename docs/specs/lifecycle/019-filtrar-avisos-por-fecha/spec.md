---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF14]
autor: Jose Javier
fecha: 2026-12-08
---

# 019 · Filtrar los avisos por fecha

Issue: #256 · Diseño: filtro por día de la pantalla de avisos, aprobado en #201 y #232 (`docs/frontend/segunda-iteracion/vistas-aprobadas/README.md`, "Ciudadanía")

## Objetivo

Con muchos avisos, encontrar los de un día concreto obliga a pulsar "Cargar más" una y otra vez. Filtrar en la app solo miraría las páginas ya cargadas y escondería las demás. Esta spec añade al listado de avisos del usuario un filtro opcional por rango de días, aplicado en el servidor y compatible con la paginación por cursor, y un selector de fechas sencillo y accesible en la pantalla de avisos.

Origen de cada parte:

- **[Reglas del proyecto]** ADR-0008 (fechas civiles con `LocalDate`, errores ProblemDetail, paginación por cursor), ADR-0005 (sin índices nuevos sin motivo), las specs `lifecycle/003` (listado), `lifecycle/005` (correo), `lifecycle/009` (contador de sin leer), `frontend/003` (pantalla de avisos) y `search/011` (los filtros `createdFrom` y `createdTo` de la bandeja), y la #256.
- **[Apuntes]** Paginación por *keyset* (cursor sobre `(created_at, id)`), uso de un índice compuesto para una igualdad más un rango en la segunda columna, y "la solución más sencilla que cumpla los atributos de calidad".

## Alcance

- Incluye:
  - `GET /api/v1/notifications` acepta `createdFrom` y `createdTo`, opcionales, con los mismos nombres y el mismo formato que la bandeja del personal (`search/011`) y el mapa: un día civil `AAAA-MM-DD` de Málaga (`Europe/Madrid`), los dos extremos incluidos.
  - Que el cursor siga funcionando con el filtro.
  - 422 si `createdFrom` es posterior a `createdTo`.
  - En la pantalla de avisos (`NotificationList`, spec `frontend/003`), dos campos de fecha "Desde" y "Hasta" y un botón "Quitar filtro".
  - La medición de la consulta con rango (decisión 6), sin índice nuevo.
- Fuera de alcance:
  - Un filtro de leídos o no leídos: el listado no lo tiene hoy (spec 003) y la #256 no lo pide. Si llega, se combina con este con un `and` más.
  - El contador de sin leer (`GET /api/v1/notifications/unread-count`, spec 009): no cambia; la campana sigue mostrando el total.
  - Marcar como leído (`:read`) y el correo (spec 005): no cambian.
  - Guardar el filtro en la URL o entre visitas, como hace la bandeja (`frontend/011`): la #256 no lo pide.
  - Filtrar por hora: el diseño aprobado es un filtro por día.

## Decisiones de diseño

1. **Días civiles, como la bandeja, no instantes.** **[Reglas del proyecto]** La #256 pide "los mismos nombres y el mismo formato que la bandeja", y la bandeja y el mapa usan `LocalDate` en `createdFrom` y `createdTo` (ADR-0008: "Instantes `Instant` en UTC [...]. Fechas civiles con `LocalDate`"). El diseño aprobado es un filtro por día. Un día civil evita que el cliente calcule la medianoche de Madrid en UTC (que cambia con el horario de verano) y que el mismo parámetro tenga dos formatos en la API. Lo decidió José el 2026-12-08, frente a la primera idea de pasar `from` y `to` como `Instant` en UTC.
2. **Cómo se convierte el día: con `shared.MalagaDays`.** `createdFrom` es el inicio de ese día en `Europe/Madrid`, incluido; `createdTo`, el inicio del día siguiente, excluido. Así `createdFrom = createdTo = 2026-12-07` da exactamente los avisos de ese día en Málaga, también los días de cambio de hora. La conversión es la de `shared` (revisión de Nacho del 2026-12-08): `shared.MalagaDays`, con `ZONE` (`Europe/Madrid`), `startOf(LocalDate)` y `startOfFollowingDay(LocalDate)`, que devuelven `Instant` (`null` con `null`) y lanzan `DateTimeException` si el instante no se puede representar; cada servicio la traduce a su error de validación con su campo. La usan `NotificationService` y, en esta misma PR, las dos copias privadas de `search` (`StaffIncidentInboxService` e `IncidentMapService`), que pasan a llamarla sin cambiar su comportamiento. Así hay una sola implementación, como pide `AGENTS.md`.
3. **Los dos son opcionales e independientes.** Solo `createdFrom`: desde ese día hasta hoy. Solo `createdTo`: hasta ese día incluido. Ninguno: como hoy.
4. **El filtro es un `and` más sobre el mismo listado.** **[Apuntes]** paginación por *keyset*. El orden (`created_at desc, id desc`) y el cursor (`createdAt`, `id` de la última fila) no cambian: la página siguiente añade "anterior al cursor" a las mismas condiciones. El token no guarda el filtro, igual que en la bandeja (`search/011`): el cliente vuelve a enviar los mismos `createdFrom` y `createdTo` con cada `pageToken`, y al cambiar el filtro empieza sin token. Un token usado con otro filtro no da error ni duplica: devuelve los avisos del filtro nuevo anteriores al cursor.
5. **Errores.** **[Reglas del proyecto]** spec `identity/002` y lo que ya hacen la bandeja y el mapa:
   - `createdFrom` posterior a `createdTo`: 422 `VALIDATION_ERROR`, con el campo `createdFrom` en `errors[]` y el mensaje "createdFrom no puede ser posterior a createdTo" (el de la bandeja).
   - Una fecha que no se puede interpretar (`2026-13-01`, `ayer`, `2026-12-07T10:00:00Z`): 400 `MALFORMED_REQUEST`, como cualquier parámetro que no se puede convertir y como `createdFrom=not-a-date` en el mapa. Decidido en la revisión de la PR #332: se sigue la regla del proyecto (spec `identity/002`) aunque el encargo pedía 422 también para el formato; 422 queda solo para `createdFrom` posterior a `createdTo` y para una fecha fuera de rango.
   - Una fecha válida pero fuera de rango al convertirla (por ejemplo, `+999999999-12-31` en `createdTo`): 422 `VALIDATION_ERROR` en ese campo, como la bandeja.
   - Sin sesión: 401, como hoy. El filtro nunca deja ver avisos de otro usuario: la condición `recipient_id` no cambia.
6. **Sin índice nuevo; una medición de comprobación.** **[Apuntes]** índice compuesto con igualdad y rango; **[Reglas del proyecto]** "sin índices nuevos salvo medición". El índice `notifications_recipient_created_idx (recipient_id, created_at desc, id desc)` (spec 003) ya sirve: igualdad en `recipient_id`, rango en `created_at` y el mismo orden que pide la consulta, así que PostgreSQL recorre solo el tramo del rango, sin ordenar, y se para al llenar la página. No hace falta medir para aprobar la spec, pero el plan incluye una comprobación: con `scripts/volume-data` (`generate --size 100000` y `restore 100000`), `EXPLAIN (ANALYZE, BUFFERS)` de la primera página y de una página con cursor, para el destinatario con más avisos, con un rango de un día y con uno de un año, con el SQL que genere Hibernate. Se acepta si el plan es un `Index Scan` sobre ese índice, sin nodo `Sort`, y lee del orden de `pageSize + 1` filas. El resultado queda en `docs/specs/lifecycle/019-filtrar-avisos-por-fecha/medicion.md`. Solo si no se cumple se propone un índice, con su propia medición.
7. **Selector sencillo y accesible.** **[Reglas del proyecto]** guía visual (`docs/frontend/guia-visual/`) y diseño aprobado (#232): el prototipo de la bandeja usa dos `<input type="date">` con etiqueta ("Creada desde", "Creada hasta"). En avisos:
   - dos campos nativos `<input type="date">` con su `<label>` visible, "Desde" y "Hasta", sin librerías nuevas (el selector nativo funciona con teclado y lector de pantalla en el móvil);
   - un botón "Quitar filtro", visible solo con algún campo relleno;
   - se aplica al cambiar un campo, como los filtros inmediatos de la bandeja (#204), y vuelve a la primera página;
   - si "Desde" es posterior a "Hasta", no se pide nada y se muestra el error junto a los campos ("La fecha de inicio no puede ser posterior a la de fin"), enlazado con `aria-describedby` y con `aria-invalid` en "Desde";
   - un día concreto es poner la misma fecha en los dos campos.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

**API**

1. Dado un usuario con avisos del 5, 6 y 7 de diciembre de 2026 (hora de Madrid), cuando pide `GET /api/v1/notifications?createdFrom=2026-12-06&createdTo=2026-12-06`, entonces recibe solo los del día 6, de su propiedad, del más reciente al más antiguo.
2. Dado un aviso creado a las 23:30 del 6 de diciembre en Madrid (22:30Z) y otro a las 00:30 del 7 (23:30Z del 6), cuando filtra por el día 7, entonces recibe solo el segundo. Dado un aviso a las 00:30 del 29 de marzo de 2026 (día de cambio de hora), cuando filtra por ese día, entonces aparece. *Integración.*
3. Dado solo `createdFrom=2026-12-06`, entonces recibe los del 6 en adelante; dado solo `createdTo=2026-12-06`, los del 6 y anteriores; sin ninguno, lo mismo que hoy.
4. Dado un filtro con más avisos que `pageSize`, cuando pide la primera página y luego la siguiente con su `nextPageToken` y el mismo filtro, entonces entre las dos recibe todos los avisos del rango, sin repetir ni saltar ninguno, en el mismo orden que sin filtro, y la última página tiene `nextPageToken` nulo.
5. Dado avisos con el mismo `created_at` en el límite de una página, cuando se pagina con el filtro, entonces el desempate por `id` sigue funcionando (ninguno se repite ni se pierde).
6. Dado avisos de otro usuario en el mismo rango, entonces nunca aparecen.
7. Dado `createdFrom=2026-12-07&createdTo=2026-12-06`, entonces responde 422 `VALIDATION_ERROR` con `createdFrom` en `errors[]` y no consulta la base de datos.
8. Dado `createdFrom=2026-13-01`, `createdTo=ayer` o `createdFrom=2026-12-07T10:00:00Z`, entonces responde 400 `MALFORMED_REQUEST` con ProblemDetail.
9. Dado un `createdTo` válido cuyo día siguiente no se puede representar, entonces responde 422 `VALIDATION_ERROR` en `createdTo`, no 500.
10. Dado un rango sin avisos, entonces responde 200 con `items` vacío y `nextPageToken` nulo.
11. Dado un usuario con avisos sin leer fuera del rango, cuando pide `GET /api/v1/notifications/unread-count`, entonces el número sigue siendo el total de sus sin leer (la campana no depende del filtro).
12. Dado sin sesión, con o sin filtro, entonces responde 401.

**Medición**

13. Dado `urbanpulse_ref_100000` de `scripts/volume-data`, cuando se ejecuta `EXPLAIN (ANALYZE, BUFFERS)` de la consulta con rango (primera página y con cursor, rango de un día y de un año, para el destinatario con más avisos), entonces el plan usa `notifications_recipient_created_idx` sin `Sort`, y el resultado queda en `medicion.md` (decisión 6).

**Pantalla de avisos (Vitest, Testing Library y MSW)**

14. Dado la pantalla de avisos, entonces muestra los campos "Desde" y "Hasta", vacíos, con su etiqueta asociada, y la lista sin filtro como hoy.
15. Dado que el usuario pone una fecha en "Desde" o "Hasta", entonces se pide `GET /api/v1/notifications` con `createdFrom` y `createdTo` (solo los que tienen valor) y sin `pageToken`, y la lista se sustituye por el resultado. "Cargar más" envía el mismo filtro con el `nextPageToken`.
16. Dado "Desde" posterior a "Hasta", entonces no se hace ninguna petición, se muestra "La fecha de inicio no puede ser posterior a la de fin" junto a los campos, enlazado con `aria-describedby`, y "Desde" tiene `aria-invalid="true"`.
17. Dado un filtro sin resultados, entonces se muestra "No tienes avisos en esas fechas" (en lugar de "No tienes avisos") y el botón "Quitar filtro".
18. Dado "Quitar filtro", entonces se vacían los dos campos, se pide la primera página sin filtro y el foco vuelve al campo "Desde".
19. Dado que la API responde un error al filtrar, entonces se muestra como los demás errores de la lista (con "Reintentar") y la pantalla no se rompe.
20. Dado un filtro activo, cuando se marca un aviso como leído, entonces se comporta como hoy y el contador de la campana se actualiza con el total.

**General**

21. Tests unitarios (`NotificationService` con el repositorio simulado: conversión del día y orden de las comprobaciones), web (`NotificationController`: 200, 400 `MALFORMED_REQUEST`, 401 y 422 `VALIDATION_ERROR` con ProblemDetail) e integración con Testcontainers (`postgres:16`; criterios 1 a 6 y 10). Después, `OpenApiContractTest` con la instantánea regenerada, `ModularityTests` y `./mvnw -B verify` en verde; en el frontend, tipos regenerados, `npm run lint`, `npm run build` y `npm test`.
22. Dado `shared.MalagaDays`, cuando convierte el 29 de marzo y el 25 de octubre de 2026 (cambios de hora) y un día cualquiera, entonces `startOf` da la medianoche de Madrid en UTC y `startOfFollowingDay` la del día siguiente (23 h y 25 h después en los días de cambio de hora); con `null` devuelve `null`; con `LocalDate.MAX`, `startOfFollowingDay` lanza `DateTimeException`. Los tests actuales de `StaffIncidentInboxService` e `IncidentMapService` siguen en verde sin tocarlos. *Unitario.*

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/notifications?pageSize=&pageToken=&createdFrom=&createdTo=` | Cualquier usuario autenticado (solo los suyos) | `createdFrom` y `createdTo` opcionales, `AAAA-MM-DD`, día de `Europe/Madrid`, los dos incluidos | 200 `CursorPage<NotificationResponse>`, sin cambios | 400 `MALFORMED_REQUEST` (fecha o `pageSize` que no se pueden interpretar) o `INVALID_PAGE_TOKEN`; 401; 422 `VALIDATION_ERROR` (`pageSize` fuera de rango, `createdFrom` posterior a `createdTo` o fecha fuera de rango) |

- Parámetros documentados en OpenAPI como en el mapa: "Día de creación inicial, incluido, en Europe/Madrid." y "Día de creación final, incluido, en Europe/Madrid.", formato `date`.
- `NotificationResponse` y `CursorPage` no cambian. Se regenera `docs/api/openapi.json` (spec `identity/007`) y los tipos del frontend.
- `NotificationService.findMine` gana los dos parámetros (`LocalDate`, nulos si no vienen). `NotificationRepository` gana las variantes con rango de las dos consultas del listado (primera página y con cursor), sin cambiar las actuales si no hace falta.

## Eventos (ADR-0004)

Ninguno. Ni se publica ni se consume nada nuevo.

## Datos (ADR-0005)

Ninguna tabla, columna ni índice nuevo (decisión 6). Ninguna migración.

## Impacto en otros módulos

- **shared (Nacho):** clase nueva `shared.MalagaDays` con su test unitario, como la propuso Nacho en la revisión (decisión 2).
- **search (Javi y Juanjo):** `IncidentMapService` y `StaffIncidentInboxService` sustituyen su conversión privada (`MALAGA_ZONE`, `startOfDay` y el cálculo de `startOfFollowingDay`) por `shared.MalagaDays`, con el mismo comportamiento y el mismo error de validación en `createdTo`. Sus tests actuales no se tocan y tienen que seguir en verde. Se copian además los nombres, el formato y el mensaje de error de su filtro de la bandeja para que la API sea igual en los dos sitios. Lo revisa Javi.
- **frontend (`NotificationList` y `notificationsApi`, de `lifecycle`, spec `frontend/003`):** criterios 14 a 20.
- **identity, incidents y urbancontext:** ninguno.
- **`scripts/volume-data`:** no cambia; solo se usa para la medición.

## Supuestos

- `[CONFIRMADO]` Nombres y formato de la bandeja (`createdFrom`, `createdTo`, `LocalDate` de `Europe/Madrid`, extremos incluidos), como pide la #256 (José, 2026-12-08).
- `[CONFIRMADO]` El listado no tiene hoy filtro de leídos (spec 003; `NotificationController.listMine` solo recibe `pageSize` y `pageToken`).
- `[CONFIRMADO]` El índice `(recipient_id, created_at desc, id desc)` existe (`V202610291000__lifecycle_create_notifications.sql`).
- `[CONFIRMADO]` Una fecha que no se puede convertir en un parámetro da 400 `MALFORMED_REQUEST` en el resto de la API (spec `identity/002`; `IncidentMapControllerTest` con `createdFrom=not-a-date`).
- `[INFERIDO]` Los avisos de `scripts/volume-data` (`sql/40-notifications.sql`, uno por cambio de estado a lo largo de un año) bastan para la medición; no hace falta generar más.
- `[INFERIDO]` Dos campos "Desde" y "Hasta" cubren el "filtro por día" del diseño (un día = la misma fecha en los dos).

## Preguntas abiertas

Ninguna que bloquee:

1. Formato no válido: resuelta en la decisión 5 (400 `MALFORMED_REQUEST`).
2. Conversión del día en `shared`: resuelta en la decisión 2 (revisión de Nacho del 2026-12-08).
3. **Un campo o dos (Fernando, diseño #232).** Sin respuesta al implementar: se usa "Desde" y "Hasta", como dice la spec (decisión 7), y se le pregunta en la descripción de la PR. Si prefiere un único campo "Día", es un cambio solo de la pantalla: la API no cambia.
