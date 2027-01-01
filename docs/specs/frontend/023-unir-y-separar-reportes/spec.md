---
estado: implementada
modulo: frontend
rf: [RF06, RF16]
autor: Fernando Pinilla Molina
fecha: 2026-12-28
---

# 023 · Unir, ver y separar reportes

[Issue #390](https://github.com/josejavigb/urbanpulse-/issues/390) · F3 · [DD-004](../../../design-docs/DD-004-incidencias-normalizadas.md) · [ADR-0029](../../../architecture/adrs/0029-separar-el-reporte-del-ciudadano-de-la-incidencia-operativa.md) · Backend en la [spec `incidents/018`](../../incidents/018-reportes-e-incidencia-operativa/spec.md)

## Objetivo

Que el personal vea en la web de qué reportes viene una incidencia, y que el operador pueda separar uno o unir dos incidencias que son la misma avería, sin usar Swagger.

## Alcance

Son dos entregas, cada una con su PR y su plan:

| Entrega | Qué se puede hacer | Qué necesita | Plan | Issue |
|---|---|---|---|---|
| 1 | Ver los reportes de una incidencia y separar uno | Nada más: `GET /incidents/{id}/reports` y `:split` ya están en `develop` | [plan.md](plan.md) | `Refs #390` |
| 2 | Unir desde los posibles duplicados de la bandeja, y ver el número de reportes en la bandeja y en el mapa | `POST /search/duplicates/{candidateId}:merge` (Javi) y el paso de `lifecycle` a la incidencia vigente (José, deuda D-35 de `incidents`) | [plan-entrega-2.md](plan-entrega-2.md) | `Closes #390` |

Fuera de alcance:

- Cambios en el backend o en el contrato.
- Lo que ve el ciudadano: su detalle y «Mis incidencias» ya funcionan por reporte.
- Decir de qué reporte es cada foto o cada comentario: la API no lo devuelve.
- Unir dos incidencias que `search` no ha propuesto como posible duplicado.
- Guardar el motivo de la separación (decisión 5).

## Decisiones de diseño

1. **Los reportes van en una tarjeta del detalle, y solo si hay más de uno.** El número sale siempre, junto a la categoría y la fecha. Con un solo reporte, la lista repetiría lo que ya dice la incidencia y costaría una petición más en cada detalle.
2. **«Separar» aparece solo cuando puede funcionar:** rol `OPERATOR`, dos reportes o más y una incidencia que no esté cerrada ni rechazada.
   - Las acciones del ciclo de vida las dicta `available-actions`, pero separar es de `incidents` y no está en esa respuesta. Añadirla cambiaría el contrato de José.
   - La web solo decide si pinta el botón. Si se equivoca, el servidor responde 409 y la pantalla lo explica.
3. **El formulario va debajo de la lista, no dentro de cada reporte.** Actualizar la incidencia vacía y vuelve a pedir la lista; dentro de ella, se perdería lo escrito. Al abrirlo recibe el foco, para que en el móvil no quede fuera de la vista.
4. **Una clave de idempotencia por cada vez que se abre el formulario** ([ADR-0026](../../../architecture/adrs/0026-repetir-operaciones-con-idempotency-key.md)). Se conserva al reintentar, aunque cambie el motivo, y así ningún reintento separa dos veces:
   - si el primer envío no llegó a guardarse, el servidor no conserva la clave y el reintento funciona;
   - si llegó pero se perdió la respuesta, el mismo motivo devuelve el mismo resultado, y otro motivo da 409 `IDEMPOTENCY_KEY_REUSED`, que la pantalla explica.
5. **El campo del motivo no promete quién lo leerá.** La API lo exige, pero hoy no lo guarda (deuda D-38 de `incidents`). Decir «Solo lo ve el personal» sería falso. La ayuda del campo pide lo que debe contar: «Por qué es otra avería».
6. **«Lo verá quien la reportó» pasa a ser «Lo verán todas las personas que la hayan reportado».** Vale para una y para varias, así que basta con cambiar una constante y ningún componente necesita saber cuántos reportes hay. El número ya se ve arriba.
7. **Los comentarios de todos los reportantes dicen «Persona que reportó».** Hoy la web solo conoce a uno (`reporterId`) y a los demás los llamaría «Personal». La lista de reportes da los ids que faltan. Mientras no se conozcan todos, un autor desconocido sale como «Personal o persona que reportó».
   - **Desde el 2026-12-29 lo dice el servidor**, con `CommentResponse.fromReporter` (deuda D-F7): la web ya no usa la lista de reportes para esto, y «Personal o persona que reportó» desaparece.
8. **Al unir, el operador elige cuál se queda y no hay ninguna marcada.** Es una decisión con consecuencias: la otra desaparece de la bandeja y del mapa. Se muestran el título y el estado de las dos para poder elegir.
9. **«Confirmar duplicado» se mantiene junto a «Unir».** Sirve cuando las dos ya están asignadas y no se pueden unir. Tiene un límite: la lista solo trae candidatos pendientes, así que uno confirmado ya no se puede unir desde la web después de recargar. Se arregla en `search` (ver «Impacto»).
10. **El número de reportes sale siempre en la bandeja y en el mapa, también «1 reporte»,** con las mismas palabras que el detalle (decisión 1). Pintarlo se acordó con Javi (Q-1 de la [spec `search/016`](../../search/016-unir-desde-el-candidato/spec.md)); `reportCount` lo da la API desde la [spec `incidents/020`](../../incidents/020-reportes-en-bandeja-y-mapa/spec.md).

## Diseño visual

Con la [guía visual](../../../frontend/guia-visual/README.md) y sus componentes: `Card`, `Button`, `TextField`, `Alert`, `StatusBadge` y las variables `--up-*`. La tarjeta sigue la maqueta [07](../../../frontend/guia-visual/07-detalle-operador.png): título, lista, formulario y dos botones. No hay colores ni componentes nuevos.

Detalle a 360 px, vista del operador:

```text
┌──────────────────────────────────┐
│ Farola apagada en Larios         │
│ ● Validada   Prioridad media     │
│ Lleva dos noches sin encender…   │
│ Alumbrado · hace 2 h · 2 reportes│
└──────────────────────────────────┘
  Acciones · Asignación · Prioridad
┌──────────────────────────────────┐
│ Reportes (2)                     │
│ ┌──────────────────────────────┐ │
│ │ Reporte 102 · hace 1 h       │ │
│ │ No funciona la farola        │ │
│ │ Está junto al portal 4.      │ │
│ │ 36.72130, -4.42140           │ │
│ │ [      Separar reporte     ] │ │
│ └──────────────────────────────┘ │
│ ┌──────────────────────────────┐ │
│ │ Reporte 101 · hace 2 h  …    │ │
│ └──────────────────────────────┘ │
│ ──────────────────────────────── │
│ Separar el reporte 102           │
│ Motivo                           │
│ [                              ] │
│ Por qué es otra avería   0 / 500 │
│ Se creará una incidencia nueva,  │
│ reportada y sin asignar, con     │
│ este reporte, sus fotos y sus    │
│ comentarios.                     │
│ [  Cancelar  ]  [   Separar    ] │
└──────────────────────────────────┘
  Fotos y vídeos · Ubicación · …
```

Bandeja a 360 px, con un candidato abierto (entrega 2):

```text
│ Incidencia relacionada #101      │
│ Similitud: 92 %                  │
│ [ Unir ]  [ Confirmar duplicado ]│
│ [ Rechazar duplicado ]           │
│ ──────────────────────────────── │
│ ¿Qué incidencia se queda?        │
│ ( ) 101 · Farola apagada         │
│     ● Asignada                   │
│ ( ) 102 · No funciona la farola  │
│     ● Reportada                  │
│ La otra desaparece de la bandeja │
│ y sus reportes pasan a esta.     │
│ [  Cancelar  ]  [     Unir     ] │
```

## Criterios de aceptación

### Entrega 1 · Ver y separar

**Ver los reportes**

1. Dada una incidencia con dos reportes, cuando un `OPERATOR`, un `TECHNICIAN` o un `ADMIN` abre su detalle, entonces lee «2 reportes» y la tarjeta «Reportes (2)» con los dos, del más reciente al más antiguo. De cada uno ve el número, la fecha, el título, la descripción y la dirección; sin dirección, las coordenadas. No aparece ningún dato de quién reportó.
2. Dada una incidencia con un solo reporte, cuando el personal abre su detalle, entonces lee «1 reporte», no aparece la tarjeta y no se pide la lista.
3. Dado un `CITIZEN`, cuando abre su reporte, entonces no ve ni el número ni la tarjeta, y no se pide la lista.
4. Dada una lista con más páginas, cuando el personal pulsa «Cargar más reportes», entonces se añaden los siguientes.
5. Dado un error al pedir la lista, cuando se abre el detalle, entonces la tarjeta lo explica y permite reintentar, y el resto del detalle funciona.
6. Dada una incidencia con reportes de Ana y de Luis, cuando el personal lee los comentarios, entonces los de los dos salen como «Persona que reportó», aunque la lista de reportes no haya cargado y aunque después se separe el reporte con el que nació la incidencia.

**Separar**

7. Dada una incidencia abierta con dos reportes, cuando el operador pulsa «Separar reporte» en el 102, entonces se abre el formulario con el número del reporte, el motivo y el aviso de lo que va a pasar, y recibe el foco.
8. Dado el formulario, cuando se envía sin motivo, entonces el campo lo pide y no se llama a la API. No admite más de 500 caracteres.
9. Dado un motivo, cuando el operador pulsa «Separar», entonces:
   - se envía `POST /incidents/{id}:split` con `reportId`, `reason` e `Idempotency-Key`;
   - se cierra el formulario y se lee «Reporte 102 separado.», con un enlace a la incidencia nueva;
   - el detalle se actualiza y la original conserva el otro reporte. El mensaje sigue a la vista aunque ya no quede más que uno.
10. Dado un 409, un 404 `REPORT_NOT_FOUND` o un fallo de conexión, cuando falla el envío, entonces la pantalla explica el motivo (tabla de abajo), el formulario sigue abierto y **el motivo sigue escrito**, también después de pulsar «Actualizar incidencia».
11. Dado un fallo de conexión o un 409, cuando se vuelve a enviar sin cerrar el formulario, entonces va la misma `Idempotency-Key`. Al cerrarlo y abrirlo de nuevo, va otra.
12. Dado un `TECHNICIAN` o un `ADMIN`, o una incidencia cerrada o rechazada, cuando se abre el detalle, entonces los reportes se ven sin «Separar reporte».
13. Mientras se envía, no se puede enviar otra vez ni cancelar.

**Quién lee lo que se escribe**

14. Dado el personal, cuando abre un campo que leen los ciudadanos, entonces lee debajo «Lo verán todas las personas que la hayan reportado». Los campos son los de la spec [`lifecycle/027`](../../lifecycle/027-rechazar-devolver-y-cerrar/spec.md): pedir información, rechazar, resolver, cerrar, reabrir y los comentarios del personal. «Solo lo ve el personal» y «Lo verá el personal» no cambian.

**Móvil y accesibilidad**

15. A 320, 360, 390, 768 y 1366 px, en tema claro y oscuro: no hay desplazamiento horizontal, ni con un título de 200 caracteres sin espacios; todo lo que se toca mide al menos 48 px; se puede separar solo con el teclado; y los errores y el resultado se anuncian en una región `aria-live`.
16. En el móvil, abriendo la web por HTTP con la dirección del ordenador, separar funciona: la clave no depende de que la página vaya por HTTPS.

### Entrega 2 · Unir

17. Dado un candidato pendiente en la bandeja, cuando el operador pulsa «Unir», entonces ve las dos incidencias con su número, su título y su estado, y ninguna marcada. Sin elegir una, el formulario lo pide y no se llama a la API.
18. Dada una elección, cuando pulsa «Unir», entonces:
    - se envía `POST /search/duplicates/{candidateId}:merge` con `survivorIncidentId` e `Idempotency-Key`;
    - la absorbida desaparece de la bandeja sin perder los filtros ni las páginas cargadas;
    - se lee «Incidencias unidas.», con un enlace a la que se queda. El mensaje se ve aunque la tarjeta desde la que se unió sea la que desaparece.
19. Dada la unión, cuando se abre la incidencia que se queda, entonces su detalle muestra los reportes de los dos ciudadanos (criterio 1).
20. Dado un 409, un 404 o un fallo de conexión al unir, entonces la pantalla explica el motivo y conserva la elección. Las reglas de la clave son las del criterio 11. Tras `DUPLICATE_CANDIDATE_NOT_MERGEABLE` o `INCIDENT_NOT_FOUND`, el aviso lleva «Volver a cargar los candidatos», que cierra el formulario y los pide otra vez.
21. Dado un error al leer una de las dos incidencias, entonces se puede reintentar y no se puede unir hasta tener las dos. Si es `INCIDENT_NOT_FOUND`, reintentar no serviría: en lugar de «Reintentar» está «Volver a cargar los candidatos».
22. Dado un candidato que se acaba de confirmar, cuando sigue en pantalla, entonces todavía ofrece «Unir». Uno rechazado, no.
23. Dado un `TECHNICIAN`, un `ADMIN` o un `CITIZEN`, entonces no ve los candidatos ni «Unir», como hasta ahora (spec [`frontend/009`](../009-gestion-de-duplicados-en-bandeja/spec.md)).
24. Los criterios 13, 15 y 16 valen también para unir.

**Número de reportes en la bandeja y en el mapa**

25. Dado un `OPERATOR`, un `TECHNICIAN` o un `ADMIN`, cuando abre la bandeja, entonces cada incidencia lee su número de reportes al final de la línea de la categoría y la fecha: «Alumbrado · Creada hace 2 h · 2 reportes». Con uno, «1 reporte».
26. Dado el personal en el mapa, también el del panel (spec [`frontend/021`](../021-panel-de-operacion/spec.md)), cuando mira la «Lista de lo que se ve», entonces de cada incidencia lee «Validada · Media · 2 reportes»; y cuando selecciona una, su tarjeta lee «Creada hace 2 h · 2 reportes». Con uno, «1 reporte».
27. Dada una unión cuya superviviente está en la lista de la bandeja, sea la de la tarjeta desde la que se unió o la relacionada, cuando termina, entonces su tarjeta lee el número de reportes que devuelve la unión, sin volver a pedir la lista.

## Contrato (ADR-0008)

No cambia. Se usan los tipos generados desde `docs/api/openapi.json`.

| Entrega | Método y ruta | Rol | Petición | Respuesta |
|---|---|---|---|---|
| 1 | `GET /api/v1/incidents/{id}` | los de hoy | — | `IncidentResponse`, con `reportCount` para el personal |
| 1 | `GET /api/v1/incidents/{id}/reports?pageSize=100` | OPERATOR, TECHNICIAN, ADMIN | — | `CursorPage<IncidentReportResponse>` |
| 1 | `POST /api/v1/incidents/{id}:split` | OPERATOR | `SplitIncidentRequest` + `Idempotency-Key` | `IncidentSplitResponse` |
| 2 | `POST /api/v1/search/duplicates/{candidateId}:merge` | OPERATOR | `survivorIncidentId` + `Idempotency-Key` | `MergeCandidateResponse` (spec `search/016`). La web usa `survivorIncidentId` y `reportCount` |
| 2 | `GET /api/v1/search/incidents` y `GET /api/v1/search/map-incidents` | los de hoy | — | Las de hoy, con `reportCount` en cada incidencia |

### Textos de los errores

Se eligen por `code`, nunca por el texto del servidor. «Actualizar» indica si el aviso lleva el botón «Actualizar incidencia».

| Entrega | Código | Texto | Actualizar |
|---|---|---|---|
| 1 | 409 `INCIDENT_NOT_SPLITTABLE` | «No se puede separar este reporte. La incidencia está cerrada o rechazada, o solo le queda un reporte.» | Sí |
| 1 | 404 `REPORT_NOT_FOUND` | «Ese reporte ya no está en esta incidencia. Puede que otra persona lo haya separado.» | Sí |
| 1 y 2 | 409 `INCIDENT_LOCKED` | El común: otra persona la ha cambiado mientras tanto | Sí, en el detalle |
| 1 y 2 | 409 `IDEMPOTENCY_KEY_REUSED` | «Ya se había hecho. El primer envío sí llegó, con otros datos. Actualiza para ver el resultado.» | Sí, en el detalle |
| 1 y 2 | 409 `IDEMPOTENCY_KEY_IN_PROGRESS` | «El envío anterior sigue en curso. Espera unos segundos y vuelve a intentarlo.» | No |
| 1 y 2 | 404 `INCIDENT_NOT_FOUND` | «No encontramos la incidencia. Puede que se haya unido a otra.» | No. En la bandeja, «Volver a cargar los candidatos» |
| 2 | 409 `INCIDENT_NOT_MERGEABLE` | «No se pueden unir así. La que desaparece tiene que estar reportada o validada, y la que se queda no puede estar cerrada ni rechazada. Prueba a quedarte con la otra.» | No |
| 2 | 409 `DUPLICATE_CANDIDATE_NOT_MERGEABLE` | «Este candidato ya no se puede unir: se rechazó, o una de las dos incidencias ya se ha unido. Vuelve a cargar los candidatos.» | No: lleva «Volver a cargar los candidatos» |
| 1 y 2 | 403, 422, 500, 404 `DUPLICATE_CANDIDATE_NOT_FOUND` y sin conexión | Los comunes de `messageFor` | No |

En la bandeja no hay «Actualizar incidencia»: los avisos de `DUPLICATE_CANDIDATE_NOT_MERGEABLE` y de `INCIDENT_NOT_FOUND` llevan «Volver a cargar los candidatos», también cuando el segundo sale al abrir el formulario.

## Límites conocidos

Vienen del backend, y esta spec no los cambia:

- **La incidencia conserva su título y su descripción** aunque se separe el reporte con el que nació. Lo que aportó cada ciudadano se lee en la tarjeta «Reportes».
- **La incidencia separada no tiene contexto urbano** ni cuenta en el panel hasta que `urbancontext` y `search` atiendan su evento (deuda D-36 de `incidents`).

## Permisos

La web solo oculta lo que no toca; quien decide es el servidor, con 403.

| | CITIZEN | TECHNICIAN | OPERATOR | ADMIN | AUDITOR |
|---|---|---|---|---|---|
| Número y lista de reportes | No | Sí, en su ámbito | Sí | Sí | Sin acceso al detalle |
| Separar | No | No | Sí | No | No |
| Unir | No | No | Sí | No | No |

## Eventos y datos

Ninguno: no se toca el backend ni la base de datos.

## Impacto en otros bloques

Cada fila la revisa su dueño. No se cambia nada suyo que no esté aquí.

| Dueño | Entrega | Ficheros, en `frontend/src/` | Qué cambia |
|---|---|---|---|
| **José** (P3) | 1 | `features/lifecycle/readers.ts` | El texto de la decisión 6 |
| | 1 | `features/lifecycle/ReasonForm.tsx` | Longitud máxima opcional: 2000 por defecto, como hoy, y 500 al separar |
| | 1 | `features/lifecycle/lifecycleMessages.ts` | Tres códigos más que ofrecen «Actualizar incidencia» |
| | 1 | `features/lifecycle/StaffActionPanel.test.tsx` | El texto que esperan cuatro casos |
| | 1 | `docs/specs/lifecycle/027-rechazar-devolver-y-cerrar/spec.md` | Una nota que enlaza la decisión 6 |
| **Javi** (P4) | 2 | `features/search/inbox/DuplicateCandidates.tsx` | El botón «Unir» y el formulario |
| | 2 | `features/search/inbox/InboxPage.tsx` | Quitar la absorbida, mostrar el resultado y pintar el número de reportes |
| | 2 | `features/search/map/MapExplorer.tsx` | El número de reportes en la lista y en la tarjeta |
| | 2 | `InboxPage.test.tsx` y `MapPage.test.tsx` | Casos nuevos del número de reportes; los que hay no cambian |
| | 2 | `features/search/inbox/inboxApi.ts` e `inbox.css` | La llamada y el estilo de la elección |
| **Juanjo** (P5) | 1 | `features/incidents/detail/`: `IncidentDetailPage.tsx`, `IncidentComments.tsx`, `IncidentHistory.tsx`, `detailActorLabel.ts`, `detailApi.ts` e `incident-detail.css` | La tarjeta, el número y el nombre de los autores |
| | 1 | En la misma carpeta, `IncidentActions.test.tsx` e `IncidentIntervention.test.tsx` | El texto que esperan |
| **Nacho** (P1) | 1 | `api/client.ts` y `client.test.ts` | `apiFetch` admite cabeceras |

Los ficheros nuevos son de Fernando: `features/incidents/detail/IncidentReports.tsx`, `lib/idempotencyKey.ts` y, en la carpeta de Javi, `features/search/inbox/MergeForm.tsx` con sus tests, `inboxApi.test.ts` y `MergeDuplicate.test.tsx`. La entrega 2 añade además el texto «N reportes» en `lib/format.ts` y, en `lib/idempotencyKey.ts`, los avisos que comparten separar y unir.

Lo que sigue se pidió antes de la entrega 2. El 2027-01-01 está en `develop` (#427, #423 y #385), salvo los confirmados en la lista (deuda de `frontend`).

**Lo que hace falta de Javi antes de la entrega 2**, en su spec de `:merge`:

- El endpoint, con el contrato acordado en #197 el 2026-12-20.
- **Que la incidencia que se queda siga saliendo en el mapa.** `IncidentMapService` oculta la incidencia `duplicateIncidentId` de cada candidato confirmado. Si el operador se queda con esa, la absorbida ya no sale y la otra tampoco: la avería desaparece del mapa.
- Recomendable: que la lista de candidatos traiga también los confirmados sin unir. Sin eso, un duplicado confirmado antes no se puede unir desde la web (decisión 9).

**Lo que hace falta de José antes de que `:merge` entre en `develop`:** la deuda D-35 de `incidents`. Sin ella, tras unir o separar, un ciudadano puede ver el historial o confirmar una incidencia que ya no es la de su reporte, y los avisos llegan a quien no toca. Falta también el autor de cada cambio en el historial: `ActorLookup` solo reconoce a un reportante, y a los demás los trataría como personal, con su nombre.

## Supuestos

- `[CONFIRMADO]` El contrato de `:split` y de la lista de reportes es el de `develop` (#407).
- `[CONFIRMADO]` `:merge` recibe `survivorIncidentId` e `Idempotency-Key`, y une desde `PENDING` y `CONFIRMED`; desde `REJECTED`, 409 (Javi, #197, 2026-12-20).
- `[CONFIRMADO]` Fernando hace las pantallas y Javi revisa la parte de la bandeja (#390).
- `[CONFIRMADO]` `:merge` responde 409 `DUPLICATE_CANDIDATE_NOT_MERGEABLE` a un candidato rechazado, obsoleto o ya unido quedándose la otra (spec `search/016`, criterio 3).
- `[CONFIRMADO]` `:merge` admite un `reason` opcional, de hasta 500 caracteres (spec `search/016`). La web no lo pide ni lo envía (Fernando, 2027-01-01).
- `[INFERIDO]` Una incidencia no pasa de 100 reportes. Si pasa, los demás se cargan con «Cargar más reportes».

## Preguntas abiertas

Ninguna. Fernando aprobó las decisiones el 2026-12-28.
