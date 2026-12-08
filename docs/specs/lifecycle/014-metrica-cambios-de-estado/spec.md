---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: []                  # métrica de negocio del DD-007 (7.2); sin RF propio
autor: Jose Javier
fecha: 2026-12-07
---

# 014 · Métrica de cambios de estado

Issue: #311 · ADR: [0027](../../../architecture/adrs/0027-observabilidad-y-pruebas-de-carga.md) (propuesto) · Diseño: [DD-007](../../../design-docs/DD-007-observabilidad-sli-slo.md), tabla de SLI de la sección 7.2 ("Métricas de negocio") · Depende de: spec [`shared/001`](../../shared/001-observabilidad/spec.md) (#236, PR #312, ya en `develop`)

## Objetivo

Ver en Grafana el flujo de trabajo de las incidencias (validaciones, asignaciones, resoluciones, cierres…) en el mismo eje de tiempo que la latencia, los errores y el pool del panel del monolito. Hoy no hay ninguna métrica de negocio: solo se sabe cuántos cambios de estado hay contando filas de `status_changes`, sin su evolución en el tiempo.

Lo usa el equipo en los experimentos de carga de la etapa 3 (#237), para relacionar lo que hace la aplicación con lo que cuesta.

## Alcance

- Incluye:
  - un contador de Micrometer `incident.status.changes` (en Prometheus, `incident_status_changes_total`) con una sola etiqueta, `to_status`;
  - que suba en 1 por cada `StatusChange` guardado, solo si su transacción hace commit, incluido el cierre automático por plazo (actor `null`);
  - un panel "Cambios de estado por minuto" en `observability/grafana/dashboards/monolith.json`, una serie por estado de destino, sin `or vector(0)`.
- Fuera de alcance:
  - alertas sobre esta métrica (no hay un umbral que tenga sentido antes de la línea base del experimento 1);
  - `incidents_created_total` y cualquier otra métrica de negocio (la de `incidents` es de Fernando);
  - etiquetas con el estado de origen, la acción, el actor, el rol, el departamento o la categoría;
  - cambiar el contrato de la API, los eventos o el esquema.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

**Contador**

1. Dado un cambio de estado manual que hace commit (por ejemplo, `:validate` de una incidencia en `REPORTED`), cuando se lee el contador, entonces `incident.status.changes{to_status="VALIDATED"}` ha subido exactamente en 1 y el de los demás estados no ha cambiado. *Integración (Testcontainers).*
2. Dado una incidencia en `VALIDATED`, cuando se asigna con `:assign` y hace commit, entonces sube en 1 `to_status="ASSIGNED"`. Dado una incidencia ya en `ASSIGNED`, cuando se reasigna, entonces también sube en 1 `to_status="ASSIGNED"`, porque también guarda un `StatusChange` (supuesto 2). *Integración.*
3. Dado una incidencia en `REPORTED`, cuando se pide información (`:request-info`), entonces sube en 1 `to_status="REPORTED"`, porque guarda un `StatusChange` `REPORTED → REPORTED` (supuesto 2). *Integración.*
4. Dado una incidencia resuelta que supera el plazo, cuando la cierra la tarea de cierre automático (actor `null`), entonces sube en 1 `to_status="CLOSED"`. Si la tarea la descarta (se reabrió, o ya no cumple el plazo), no sube. *Integración.*
5. Dado un cambio que falla antes de guardar el `StatusChange` (transición no válida, 409; rol que no corresponde, 403; incidencia que no existe, 404), entonces ningún contador cambia. *Integración.*
6. Dado un cambio cuyo `StatusChange` ya se ha guardado, cuando algo posterior en la misma transacción lanza una excepción y la transacción se deshace, entonces ningún contador cambia y no queda ningún `StatusChange`. *Integración, forzando el fallo después del guardado.*
7. Dado el componente que cuenta, cuando se registra un cambio dentro de una transacción, entonces el contador no sube hasta el commit; si la transacción termina con *rollback*, no sube; y si se llama sin una transacción activa, falla en lugar de contar. *Unitario, con `SimpleMeterRegistry`.*
8. Dado el monolito recién arrancado, cuando se leen las métricas, entonces existe `incident_status_changes_total` para cada uno de los 8 valores de `IncidentStatus`, a 0, y para ningún otro valor. *Integración.*

**Exposición**

9. Dado un cambio de estado que hace commit, cuando se pide `/actuator/prometheus` en el **puerto de gestión**, entonces la respuesta contiene `incident_status_changes_total{...to_status="<estado>"...}` con el valor esperado. En el puerto de la API, `/actuator/prometheus` sigue respondiendo 404. *Integración, como `ManagementEndpointsIntegrationTest` (`@LocalManagementPort`).*
10. Dado la salida de `/actuator/prometheus`, entonces las series de `incident_status_changes_total` no tienen más etiquetas propias que `to_status` (las comunes que añada la configuración de `shared/001`, si las hay, aparte), y ninguna contiene ids, correos, nombres, motivos ni ubicaciones. *Integración.*

**Panel**

11. Dado `monolith.json`, entonces tiene un panel "Cambios de estado por minuto" debajo de los de k6 frente al servidor (`gridPos` `x: 0`, `y: 48`, `w: 24`), sin que cambie la posición de ningún otro panel, con la consulta `sum by (to_status) (rate(incident_status_changes_total{job="backend"}[$__rate_interval])) * 60`, una serie por estado de destino, y el JSON sigue siendo válido. No usa `or vector(0)`: el paso del job `observability` del CI que lo comprueba sigue en verde. *CI y revisión del JSON.*
12. Dado `docker compose --profile app --profile observability up` y unos cuantos cambios de estado (por ejemplo, con la demo de `scripts/demo-data`), entonces el panel muestra sus series por estado de destino. *Manual, con captura en la PR.*

**General**

13. Sin dependencias nuevas en el `pom.xml`: se usa el `MeterRegistry` que ya da Spring Boot con Actuator (ADR-0027). `ModularityTests`, `OpenApiContractTest` (la API no cambia) y `./mvnw -B verify` pasan enteros, y el job `observability` del CI sigue en verde.

## Contrato (ADR-0008)

La API REST no cambia. Lo nuevo es una métrica, que solo sale por `/actuator/prometheus` en el puerto de gestión (8081, sin publicar; ADR-0027):

| Métrica (Micrometer) | En Prometheus | Tipo | Etiquetas | Cuándo sube |
|---|---|---|---|---|
| `incident.status.changes` | `incident_status_changes_total` | *counter* | `to_status`: uno de los 8 valores de `IncidentStatus` (`REPORTED`, `VALIDATED`, `REJECTED`, `ASSIGNED`, `IN_PROGRESS`, `RESOLVED`, `REOPENED`, `CLOSED`), con el nombre del enum | En 1, después del commit de la transacción que guarda un `StatusChange`, con su `toStatus` |

Descripción de la métrica: "Cambios de estado de las incidencias confirmados, por estado de destino".

### Cómo se cuenta, y por qué así

- **Un solo punto de conteo por cada guardado de `StatusChange`.** Hoy se guardan en tres sitios, todos de `lifecycle` y todos dentro de una transacción (`@Transactional`):
  - `StatusChangeService.applyTransition`: `:validate`, `:reject`, `:start`, `:resolve`, `:close`, `:reopen` y el cierre automático (`closeResolvedByDeadline`, actor `null`);
  - `StatusChangeService.requestInfo`: `REPORTED → REPORTED`;
  - `AssignmentService.recordAssignment`: `:assign`, también en la reasignación `ASSIGNED → ASSIGNED`.

  Justo después de cada guardado se avisa a un componente interno de `lifecycle` con el `toStatus` guardado. Ese componente no sube el contador en ese momento: registra una `TransactionSynchronization` de Spring cuyo `afterCommit` hace el `increment()`.
- **Después del commit**, porque solo entonces el cambio existe. Si se contara al guardar, una transacción que se deshace después (por ejemplo, porque falla la auditoría o un paso posterior) dejaría el contador por encima de las filas de `status_changes`. Con `afterCommit`, un *rollback* no cuenta nada, y cada commit cuenta exactamente lo que ha guardado.
- **Sin eventos de dominio.** No se cuenta escuchando `IncidentStatusChanged`, por tres motivos:
  - un `@ApplicationModuleListener` es asíncrono y de entrega al menos una vez (ADR-0004): podría contar dos veces el mismo cambio;
  - cualquier listener transaccional deja una publicación en `event_publication`, que es una escritura más por cada cambio de estado y una serie más en `sli_outbox_*` (spec `shared/001`), sin necesidad;
  - `requestInfo` y la reasignación no publican `IncidentStatusChanged`, así que no se contarían todos los `StatusChange`.
- **Sin transacción activa, falla.** Todo guardado de un `StatusChange` va dentro de una transacción; si alguien lo llamara fuera, sería un error de programación y no debe contar en silencio (criterio 7).
- **Los 8 contadores se registran al arrancar, a 0.** Así existe la serie desde el principio, `rate()` ve también el primer incremento, y el panel distingue "a 0" (la aplicación responde y no hay cambios) de "Sin datos" (no se leen las métricas), sin `or vector(0)`. El conjunto de valores es fijo: lo da el enum, no lo que llega en tiempo de ejecución.
- **Límite conocido:** si el proceso muere entre el commit y el `afterCommit`, ese cambio no se cuenta. Es un contador de operación, que además vuelve a 0 en cada arranque (Prometheus lo trata con `rate()`); el total exacto sigue estando en `status_changes`.

### Panel de Grafana

En `observability/grafana/dashboards/monolith.json` (panel "Monolito"), un panel de serie temporal más:

- título: "Cambios de estado por minuto";
- posición: debajo de los dos paneles de k6 frente al servidor, que terminan en `y: 48`, a todo el ancho (`x: 0`, `y: 48`, `w: 24`, `h: 8`). Los demás paneles no se mueven (indicación de Nacho en la PR #316; comprobado en `develop` que esa fila está libre);
- consulta: `sum by (to_status) (rate(incident_status_changes_total{job="backend"}[$__rate_interval])) * 60`;
- leyenda: `{{to_status}}`; unidad: cambios por minuto;
- sin `or vector(0)`: si Prometheus no lee el backend, el panel dice "Sin datos".

## Eventos (ADR-0004)

- Publica: nada nuevo.
- Consume: nada. No se cuenta con eventos (ver "Cómo se cuenta").

## Datos (ADR-0005)

Sin migraciones ni tablas nuevas. La métrica vive en memoria y Prometheus guarda sus series en su volumen (spec `shared/001`).

## Impacto en otros módulos

- **`observability/grafana/dashboards/monolith.json` (Nacho, `shared/001`):** un panel nuevo, sin cambiar los suyos. Lo revisa él.
- **`shared` y la configuración común (Nacho):** ninguno. Se usa el `MeterRegistry` y el puerto de gestión de `shared/001`, sin tocar `application.yml` ni el `pom.xml`.
- **`incidents` (Fernando):** ninguno. `IncidentStatus` solo se lee (para el conjunto fijo de etiquetas), y la métrica `incidents_created_total` sigue siendo suya.
- **Demás módulos:** ninguno. La API, los eventos y el esquema no cambian.

## Supuestos

- `[CONFIRMADO]` La métrica, su nombre y su etiqueta son los de la tabla de SLI del DD-007 (sección 7.2, "Métricas de negocio"), validado el 1 de diciembre, y los del issue #311.
- `[INFERIDO]` **Se cuenta cada `StatusChange` guardado, también los que no cambian de estado**: la solicitud de información (`REPORTED → REPORTED`) y la reasignación (`ASSIGNED → ASSIGNED`). Es lo que pide el issue ("una vez por cada `StatusChange` guardado") y hace que el contador cuadre con las filas de `status_changes` por `to_status`. En la práctica, `to_status="REPORTED"` son solicitudes de información, porque crear una incidencia no guarda ningún `StatusChange`.
- `[INFERIDO]` La etiqueta lleva el nombre del enum (`IN_PROGRESS`), igual que la API y la base de datos, para no tener una traducción más.
- `[INFERIDO]` El componente que cuenta es interno de `lifecycle` (un subpaquete, no la API pública): ningún otro módulo lo necesita.
- `[CONFIRMADO]` Esta spec necesita lo de `shared/001` (Actuator, el registro de Prometheus, el puerto de gestión, `monolith.json` y el job `observability` del CI). La PR #312 ya está en `develop`, con el puerto de gestión (`MANAGEMENT_PORT`, 8081), `monolith.json` y el job `observability` del CI tal como los usa esta spec.

## Preguntas abiertas

Ninguna.
