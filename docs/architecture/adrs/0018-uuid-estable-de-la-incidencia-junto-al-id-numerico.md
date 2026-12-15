---
status: accepted
date: 2026-12-08
---

# Añadir un UUID estable a la incidencia junto al id numérico

## Contexto

En la segunda iteración, la auditoría y los datos externos salen del monolito ([DD-001](../../design-docs/DD-001-arquitectura-segunda-iteracion.md), §6.2 y §7.2). Entre servicios, la incidencia debe identificarse con un valor estable que no dependa del `Long` local, que no sale del monolito. El [DD-004](../../design-docs/DD-004-incidencias-normalizadas.md) (§8) lo marca como "UUID adicional manteniendo rutas" y exige un ADR coordinado con el DD-001.

Atributos medibles (R2 del DD-004): todas las incidencias, también las anteriores a la migración, tienen un UUID no nulo y distinto; el UUID no cambia nunca; ninguna ruta, cursor ni enlace actual cambia.

Este ADR cubre la spec [incidents/015](../../specs/incidents/015-uuid-de-la-incidencia/spec.md) (issue #196). No incluye el sobre común de eventos entre servicios (DD-001 §7.2), que tendrá su propio ADR.

## Opciones consideradas

1. **Columna nueva `uuid` junto al `Long`** (alternativa A del DD-001). Una migración pequeña; no toca otras tablas ni rutas. Conviven dos identificadores.
2. **El UUID sustituye al `Long` como clave primaria** (B). Un solo identificador, pero obliga a migrar 10 tablas de cinco módulos, una veintena de rutas, los cursores y el frontend, a mitad de iteración.
3. **Columna nueva y, además, UUID en las rutas `/incidents/{uuid}`** (C). Permite compartir enlaces entre servicios, pero duplica cada ruta o rompe las actuales, sin que nadie lo pida hoy.

## Decisión

Opción 1.

- `incidents.uuid uuid not null default gen_random_uuid()`, con restricción `unique`. En las filas existentes, PostgreSQL asigna un UUID distinto al añadir la columna. El valor por defecto se mantiene para la carga SQL de volumen, que no conoce la columna.
- `Incident` genera el UUID en el alta (`UUID.randomUUID()`) y es inmutable (`updatable = false`).
- El `Long` sigue siendo la clave primaria y el identificador de las URL, los cursores y las claves de los demás módulos.
- `uuid` se expone en `IncidentResponse` e `IncidentSummary`. Solo se añaden campos al contrato (ADR-0008).
- `IncidentCreated` añade `incidentUuid` como último componente. El resto de eventos sigue con el `Long` (DD-001 §7.2: solo lo añaden los que salen del monolito).
- La fachada `IncidentService` ofrece `uuidOf(Long)` e `idOf(UUID)`, que lanzan `IncidentNotFoundException` si no existe y no exigen rol ni usuario actual, para servir desde un listener.

## Consecuencias

- (+) Cambio mínimo y reversible: ninguna ruta, cursor ni enlace actual se rompe.
- (+) Los servicios de auditoría y de datos externos tienen un identificador estable que no depende del monolito.
- (+) Se puede adoptar la opción 3 más adelante sin romper nada.
- (−) Conviven dos identificadores; hay que decir en cada contrato cuál se usa (entre servicios, solo el UUID).
- (−) `IncidentCreated` y `IncidentResponse` ganan un componente: hay que actualizar sus construcciones en tests de otros bloques, sin cambiar su lógica de producción.
- (−) Las publicaciones de `IncidentCreated` guardadas antes del cambio no llevan `incidentUuid`: se deserializan con valor nulo y los consumidores deben tolerarlo (spec, criterio 7).
- Criterio para revisar la decisión: si se necesitan enlaces con UUID entre servicios, valorar la opción 3 con un ADR nuevo.

## Verificación

- Test de integración con Testcontainers (`postgres:16`) que inserta filas con el esquema anterior y comprueba que, tras la migración, todas tienen UUID no nulo, distinto y estable al reiniciar.
- Tests de la fachada (`uuidOf` e `idOf` inversos, `IncidentNotFoundException`, sin usuario en sesión) y del evento (`incidentUuid` igual al de la fila, y evento antiguo sin él procesado sin errores).
- `OpenApiContractTest`: solo campos añadidos. `ModularityTests`: sin cambios.

Se pide la revisión de Nacho (@IgnacioUMA) como coordinador del DD-001. El modelo C4 no cambia: no hay contenedores ni relaciones nuevas.
