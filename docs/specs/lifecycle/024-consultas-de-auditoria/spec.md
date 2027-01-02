---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF02, RF12, RF18]
autor: Jose Javier
fecha: 2026-12-26
---

# 024 · Consultas de auditoría

## Objetivo

Que un auditor o un administrador pueda saber qué pasó con una incidencia, y cuánto y a qué ritmo se trabaja, preguntando al servicio de auditoría.

El servicio ya guarda cada acción ([spec 022](../022-envio-a-auditoria/spec.md)), pero no tiene ninguna ruta para leerla. Esta spec añade cinco rutas de lectura y las tablas que las hacen rápidas. Es el paso 4 del [DD-003](../../../design-docs/DD-003-servicio-auditoria.md) y del [ADR-0020](../../../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md).

## Requisitos funcionales

| Requisito | Qué pide | Cómo se cumple aquí |
|---|---|---|
| RF18 | Registrar acciones administrativas, decisiones asistidas y cambios relevantes | Lo registrado se puede consultar, con filtros e indicadores |
| RF12 | Que los cambios de estado queden auditados | Filtrando por el UUID de una incidencia sale su historia completa |
| RF02 | Permisos distintos para cada rol | Solo leen el auditor y el administrador |

## Alcance

- Incluye:
  - Las cinco rutas de lectura del DD-003 (7.2), con sus filtros y límites.
  - Tres tablas resumen, que se actualizan con cada evento, y la forma de reconstruirlas.
  - La comprobación del token y del rol en el propio servicio.
  - Las métricas del servicio en Prometheus.
- Fuera de alcance:
  - La caché de los indicadores ([#388](https://github.com/josejavigb/urbanpulse-/issues/388)) y el panel ([#206](https://github.com/josejavigb/urbanpulse-/issues/206)).
  - La prueba con el servicio caído ([#382](https://github.com/josejavigb/urbanpulse-/issues/382)) y las mediciones con k6.
  - Copiar los datos anteriores de `audit_logs`, o retirarla: con `URBANPULSE_AUDIT_MODE=local` es el único sitio donde queda la auditoría.
  - Los periodos de las incidencias unidas o separadas, y el UUID de la otra incidencia: llegarán cuando se publiquen esos eventos. Hasta entonces, si llega uno, se guarda y cuenta como acción.
    > **Nota (2027-01-01):** ya están, en la spec [`lifecycle/030`](../030-uniones-y-separaciones-en-auditoria/spec.md).
  - El `postgres_exporter` sobre `audit-db`, que va con las mediciones de k6.

## Decisiones de diseño

1. **Los indicadores se leen de tablas resumen, no del registro** (**CQRS**). El registro se escribe; las tablas resumen se consultan.
   - **Problema:** calcular sobre el registro recorre muchas filas en cada petición, y el objetivo es un p95 de 500 ms (RQ-5 del DD-003).
   - **Se descarta** calcular siempre al consultar. Una medición previa, con 100.000 incidencias, 555.000 eventos de un año y 2 núcleos, no lo cumple con cuatro consultas a la vez:

     | Consultas a la vez | Sobre el registro (p95) | Con tablas resumen (p95) |
     |---|---|---|
     | 1 | 266 ms | 181 ms |
     | 4 | 985 ms | 403 ms |
     | 10 | 2.493 ms | 1.073 ms |

   - **Es una medición previa:** la comparación se repite al medir las consultas, en `medicion.md`, y el RQ-5 se confirma con k6. Con diez a la vez tampoco se cumple; lo más caro son la mediana y el p90, que cubrirá la caché (#388).
   - *(26 de diciembre de 2026)* Repetida con las consultas definitivas ([medicion.md](medicion.md#calcular-sobre-el-registro-o-leer-las-tablas-resumen)), las tablas resumen son unas cuatro veces más rápidas. Con un año de periodo y cuatro consultas a la vez, el p95 es de 506 ms, en el límite del objetivo.
   - **Coste:** guardar un evento pasa de 0,6 a 2 ms (p95). Nadie espera por ello, porque el envío va aparte.
2. **Las tablas resumen se actualizan en la misma transacción que el evento, y solo si es nuevo** (**Idempotent Consumer**). Así no pueden contar dos veces un evento repetido ni quedarse sin uno guardado (**fiabilidad**).
3. **Los periodos de una incidencia se recalculan enteros con cada cambio de estado.**
   - **Problema:** los eventos pueden llegar desordenados.
   - Se bloquea la incidencia, se borran sus periodos y se vuelven a calcular desde el registro. Hay un solo camino, y el resultado no depende del orden de llegada.
   - **Se descarta** recalcular solo cuando llega uno desordenado, como preveía el DD-003: son dos caminos que tendrían que dar siempre lo mismo (**mantenibilidad**). Una incidencia tiene pocos eventos, así que rehacerla es barato.
4. **Solo se guardan periodos terminados y sin huecos.** Un periodo termina cuando el siguiente cambio sale de ese mismo estado. Si no encaja, falta un evento por llegar: el periodo no se guarda hasta que llegue, en vez de dar una duración falsa.
5. **Las tablas se reconstruyen con un proceso de administración**, no con una ruta ni en cada arranque.
   - **Problema:** al desplegar esta versión ya hay eventos sin resumir, y un error de cálculo tiene que poder corregirse.
   - Es la misma imagen del servicio, con la misma configuración, lanzada a propósito.
   - **Se descarta** una ruta HTTP, porque abriría una operación pesada a la red, y hacerlo en cada arranque, porque lo alargaría sin necesidad.
6. **El servicio comprueba el token por su cuenta, solo con la clave pública** (**mínimo privilegio**, [ADR-0024](../../../architecture/adrs/0024-firmar-los-tokens-con-rs256.md)). Puede verificar un token, pero no crearlo, y funciona aunque la aplicación esté caída (**seguridad** y **disponibilidad**).
7. **Cada ruta tiene su DTO, con la lista de lo que sí se envía** (**minimización de datos**). Una columna nueva no sale por descuido.
8. **El listado se ordena por fecha y `eventId`.** El cursor lleva esos dos datos. Con el id de la fila bastaría descodificarlo para leer un dato interno.
9. **Las métricas son las que Micrometer ya da por ruta y código de respuesta.** En la ruta que recibe, 201 es un evento nuevo, 200 uno repetido y 400 o 422 uno rechazado. **Se descartan** contadores propios: dirían lo mismo con más código (**observabilidad**).

## Justificación del diseño

| Decisión | Mejora | Coste |
|---|---|---|
| Tablas resumen | Consultas más rápidas (**rendimiento**) | Más código, y guardar cada evento cuesta más (**mantenibilidad**) |
| Recalcular la incidencia entera | El orden de llegada da igual (**fiabilidad**) | Se rehacen periodos que no han cambiado (**rendimiento**) |
| Reconstrucción a propósito | Se corrige un error sin tocar el registro (**fiabilidad**) | Hay que acordarse de lanzarla al desplegar (**coste**) |
| Verificar el token en el servicio | No depende de la aplicación (**disponibilidad**) | El código de verificación está en dos sitios (**mantenibilidad**) |

## Criterios de aceptación

**Quién puede leer** (en las cinco rutas)

1. Dado un token de `AUDITOR` o de `ADMIN`, entonces responde 200.
2. Dado un token de `CITIZEN`, `OPERATOR` o `TECHNICIAN`, entonces responde 403 `FORBIDDEN`.
3. Dada una petición sin token, entonces responde 401 `UNAUTHENTICATED`. Con uno caducado, alterado, firmado con otra clave o sin firma, 401 `INVALID_TOKEN`.
4. Dada la clave de servicio y ningún token, entonces una ruta de lectura responde 401.
5. Dado un token de `ADMIN` y ninguna clave de servicio, entonces `/internal/v1/audit-events` responde 401 y no guarda nada.
6. Dado el servicio sin `JWT_PUBLIC_KEY`, o con un valor que no es una clave pública RSA, entonces no arranca, y el error nombra la variable sin enseñar su valor.

**Listado de eventos**

7. Dada una incidencia con varias acciones, cuando se filtra por su UUID, entonces salen todas, de la más reciente a la más antigua.
8. Dados varios filtros a la vez, entonces solo salen los eventos que los cumplen todos. `from` se incluye y `to` no.
9. Dados eventos con la misma fecha, cuando se recorren las páginas, entonces cada uno sale una sola vez, y la última página no trae `nextPageToken`.
10. Dada una acción de un ciudadano, entonces `actor` lleva su id y su rol, y `name` es nulo. Si es del sistema, `actor` es nulo.
11. Dado un evento que nunca llevó texto, entonces `detail` es nulo. Si lo llevó y se borró, `detail` es `{"text": null, "deleted": true}`.
12. Dado un evento con `incidentUuid`, entonces su `resourceType` es `INCIDENT` y su `resourceId` es nulo, y sale al filtrar por `resourceType=INCIDENT`.

**Indicadores**

13. Dadas varias acciones, entonces `activity` las cuenta por tipo y por día, o por semana de lunes a domingo. Solo cuentan los días pedidos, aunque la semana empiece antes.
14. Dada una acción a las 00:30 de Madrid, entonces cuenta en ese día, en horario de verano y en el de invierno.
15. Dados los dos días de cambio de hora, entonces cada acción cuenta en su día, y un periodo que los cruza dura el tiempo real transcurrido.
16. Dados varios periodos terminados, entonces `state-durations` da la mediana, el p90 y cuántos son, por estado. Un periodo cuenta si termina dentro del intervalo, aunque empezara antes. Los estados salen en el orden del ciclo de vida.
17. Dada una incidencia que sigue en un estado, entonces ese periodo no cuenta.
18. Dada un alta y su validación, entonces el periodo en `REPORTED` va de una a otra.
19. Dado un evento que no cambia el estado (pedir información, cambiar la prioridad, reasignar una incidencia ya asignada), entonces no corta ningún periodo. Reasignar una en curso sí cambia el estado, y lo corta.
20. Dadas acciones del personal, de ciudadanos y del sistema, entonces `staff-activity` solo cuenta las del personal, una fila por persona y paginado.
21. Dadas una reapertura y un rechazo, entonces `reopened-rejected` los cuenta en su día o en su semana. Dos reaperturas de la misma incidencia cuentan dos.

**Tablas resumen**

22. Dado un evento que llega dos veces, entonces las tres tablas quedan igual que con uno.
23. Dados los mismos eventos en cualquier orden, o dos a la vez de la misma incidencia, entonces los periodos son los mismos.
24. Dado un cambio de estado que falta, entonces el periodo afectado no cuenta. Cuando llega, los periodos quedan completos.
25. Dado un fallo al actualizar una tabla resumen, entonces el evento tampoco se guarda, y al reenviarlo se guarda entero.
26. Dado un texto que se borra, entonces el registro y los indicadores no cambian.

**Reconstrucción**

27. Dadas unas tablas resumen vacías o con datos erróneos, cuando se reconstruyen, entonces quedan igual que recibiendo los eventos uno a uno. Repetirlo no cambia nada.
28. Dado un evento que llega durante la reconstrucción, entonces espera, y al terminar cuenta una sola vez.
29. Dado un fallo a mitad, entonces las tablas quedan como estaban y el proceso termina con un código distinto de 0.
30. Dado un arranque normal del servicio, entonces no se reconstruye nada.

**Límites, errores y contrato**

31. Dado un valor que no se puede leer, entonces responde 400: `MALFORMED_REQUEST` si es una fecha, un UUID o un número mal escritos, e `INVALID_PAGE_TOKEN` si es el `pageToken`.
32. Dado un valor que se lee pero no vale, entonces responde 422 `VALIDATION_ERROR` y dice cuál es. No valen:
    - un `pageSize` fuera de 1 a 100;
    - unas estadísticas sin `from` o `to`, o de más de 366 días;
    - un `from` posterior a `to`.

    Ningún mensaje de error, tampoco los 400, enseña nombres internos del código.
33. Dada cada una de las cinco rutas, entonces un test compara su respuesta entera, campo a campo. No aparecen el id de la fila, la huella, la sal, `payload`, la versión ni la fecha de llegada.
34. Dado el contrato publicado, entonces coincide con `services/audit/docs/openapi.json`.

**Métricas**

35. Dado un evento nuevo, uno repetido y uno rechazado, entonces `/actuator/prometheus` los cuenta por separado, y da el tiempo de cada ruta de lectura en tramos, con uno en 500 ms.
36. Dada una petición con filtros, entonces ni los ids ni los UUID aparecen en las etiquetas.

## Contrato (ADR-0008)

Las rutas son las del servicio. El prefijo `/audit` del DD-003 lo pondrá el proxy de la web. Todas piden `AUDITOR` o `ADMIN` y pueden responder 400, 401, 403, 422 y 500 en ProblemDetail.

| Ruta (`GET`) | Parámetros | Respuesta 200 |
|---|---|---|
| `/api/v1/audit-events` | `incidentUuid`, `resourceType`, `actorId`, `type`, `from`, `to`, `pageSize`, `pageToken` | `CursorPage<AuditEventResponse>` |
| `/api/v1/audit-stats/activity` | `from`, `to`, `groupBy` | `ActivityResponse` |
| `/api/v1/audit-stats/state-durations` | `from`, `to` | `StateDurationsResponse` |
| `/api/v1/audit-stats/staff-activity` | `from`, `to`, `pageSize`, `pageToken` | `CursorPage<StaffActivityResponse>` |
| `/api/v1/audit-stats/reopened-rejected` | `from`, `to`, `groupBy` | `ReopenedRejectedResponse` |

- **Fechas del listado:** instantes en UTC, opcionales. Es como funciona hoy `audit-logs`.
- **Fechas de las estadísticas:** días de Madrid (`YYYY-MM-DD`), obligatorios, los dos incluidos y 366 como mucho. Es como los pide el panel de operación (spec [`search/012`](../../search/012-indicadores-del-panel/spec.md)).
- **`groupBy`:** `DAY` (por defecto) o `WEEK`. En `WEEK`, `periodStart` es el lunes.
- **`pageSize`:** 20 por defecto.
- **Sin datos:** la lista va vacía. Un día sin acciones no aparece, y un UUID que no existe da una lista vacía, no un 404.

```java
record CursorPage<T>(List<T> items, String nextPageToken) {}

record AuditEventResponse(UUID eventId, String type, Instant occurredAt, UUID incidentUuid,
                          String resourceType, Long resourceId, Actor actor,
                          String fromStatus, String toStatus, Detail detail) {
    record Actor(Long id, String role, String name) {}
    record Detail(String text, boolean deleted) {}
}

record ActivityResponse(List<Item> items) {
    record Item(LocalDate periodStart, String type, long count) {}
}

record StateDurationsResponse(List<Item> items) {
    record Item(String status, double medianHours, double p90Hours, long sampleSize) {}
}

record StaffActivityResponse(Long actorId, String role, String name, long count) {}

record ReopenedRejectedResponse(List<Item> items) {
    record Item(LocalDate periodStart, long reopened, long rejected) {}
}
```

`activity` y `reopened-rejected` no se paginan: su tamaño lo acotan los 366 días. `state-durations` sigue el ciclo de vida: `REPORTED`, `VALIDATED`, `ASSIGNED`, `IN_PROGRESS`, `RESOLVED`, `REOPENED`, `CLOSED` y `REJECTED`. Un estado desconocido va al final; si hay varios, por orden alfabético. `staff-activity` se ordena por `actorId`, que no cambia aunque lleguen eventos entre dos páginas. El rol y el nombre son los del último evento de esa persona como personal (`OPERATOR`, `TECHNICIAN`, `ADMIN` o `AUDITOR`): si su cuenta ya no existe, sigue saliendo con su nombre.

**Configuración:** `JWT_PUBLIC_KEY`, la misma variable y el mismo formato que en la aplicación (spec [`identity/015`](../../identity/015-tokens-rs256/spec.md)). La privada nunca llega al servicio.

**Reconstrucción:**

```bash
docker compose --profile app run --rm audit-service --spring.profiles.active=rebuild
```

Termina con 0 si va bien. Se lanza una vez al desplegar esta versión: hasta entonces, los indicadores solo cuentan lo recibido desde el despliegue. Mientras dura:

- **Los eventos nuevos esperan.** Si la aplicación se cansa de esperar, los reenvía más tarde, y el id evita que cuenten dos veces.
- **Las consultas siguen respondiendo** con los datos de antes, hasta que termina y se ven todos los nuevos a la vez.

## Eventos (ADR-0004)

No cambia el evento que se recibe ni se publica ninguno.

## Datos (ADR-0005)

Una migración nueva del servicio crea tres tablas. `audit_events` y `audit_event_texts` no cambian de columnas.

| Tabla | Una fila por | Para qué |
|---|---|---|
| `activity_by_day` | Día y tipo de acción | `activity` y `reopened-rejected` |
| `staff_activity_by_day` | Día y persona del personal | `staff-activity` |
| `incident_state_periods` | Periodo terminado de una incidencia en un estado | `state-durations` |

- **La actividad por persona no guarda el tipo de acción**, porque ninguna ruta lo lee. Si hiciera falta, se añade y se reconstruye.
- **El día** se calcula en hora de Madrid al guardar; las fechas siguen en UTC.
- **Índices por incidencia:** uno en `audit_events` y otro en `incident_state_periods`. Cada cambio de estado lee los eventos de su incidencia y borra sus periodos; sin ellos se recorrería la tabla entera en cada evento (**rendimiento**).
- **Los demás índices:** los propuestos en el DD-003 se comprueban con `EXPLAIN ANALYZE`, con y sin cada uno. El que no aporte no entra, porque cuesta espacio y escrituras.

## Impacto en otros módulos

La aplicación no cambia: ni su código ni su contrato. Fuera del servicio cambian:

- **Docker Compose:** el servicio recibe `JWT_PUBLIC_KEY`. Quien ya arranca la aplicación con Docker la tiene en su `.env`.
- **Prometheus:** un objetivo nuevo. Las alertas de hoy filtran por `job="backend"`, así que no cambian.
- **DD-003, con notas con fecha:**
  - 7.2: el receptor responde 422 a un sobre no válido, y `reopened-rejected` cuenta acciones, no incidencias distintas.
  - 7.3: el registro no guarda el evento original, sino sus datos propios, y `staff_activity_by_day` no guarda el tipo de acción.
  - 7.3 y 7.4: los periodos se recalculan siempre.
- **ADR-0020, con notas con fecha:** los periodos se recalculan siempre, y el receptor también responde 422.
- **Guías:** el README del servicio, `docs/architecture.md`, `docs/development.md` y `.env.example`.

## Supuestos

- `[CONFIRMADO]` Leen `AUDITOR` y `ADMIN`, y nadie más.
- `[CONFIRMADO]` Las tablas resumen se actualizan con el evento, y los periodos se recalculan siempre.
- `[CONFIRMADO]` Los errores siguen la regla de la aplicación: 400 si no se puede leer, 422 si se lee pero no vale.
- `[CONFIRMADO]` Todo evento con `incidentUuid` es de tipo `INCIDENT`: lo son todos los que envía la aplicación.
- `[INFERIDO]` El personal son `OPERATOR`, `TECHNICIAN`, `ADMIN` y `AUDITOR`. El rol `UNKNOWN`, de una cuenta que ya no existe, no cuenta como personal, porque podría ser un ciudadano.
- `[INFERIDO]` De una incidencia anterior al envío solo cuentan los periodos cuyos dos extremos están en el registro.
- `[INFERIDO]` Dos cambios de una incidencia con la misma fecha exacta se ordenan por `eventId`, para que el resultado no dependa de cuál llegó antes.

## Preguntas abiertas

Ninguna.
