---
estado: implementada    # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF09, RF12]
autor: Fernan
fecha: 2026-10-29
---

# 007 · Bloqueo de fila en los cambios de estado y lectura con bloqueo para `lifecycle`

Issue: #111

## Objetivo

Que dos cambios de estado simultáneos sobre la misma incidencia no se pisen (deuda D-02), y que P3 tenga una lectura con bloqueo para los caminos que no pasan por `changeStatus`: la reasignación (spec `lifecycle/002`, #100) y "solicitar información". Es la primera de tres specs que alinean `incidents` con develop (007 bloqueo, 008 acceso del personal, 009 categoría del catálogo), y la que desbloquea a P3.

## Alcance

- Incluye:
  - Bloqueo de fila en `IncidentService.changeStatus`.
  - Un método público `IncidentService.findByIdForUpdate` para P3.
  - `IncidentLockedException` (409 `INCIDENT_LOCKED`) cuando se agota la espera del bloqueo.
  - Si `IncidentService.changePriority` (spec `lifecycle/004`, #109) ya está en develop cuando se implemente esta spec, también lee con el bloqueo (D-L14 de `lifecycle`).
  - Actualizar `docs/specs/incidents/deuda-tecnica.md`: D-02 y D-07 cerradas.
- Fuera de alcance:
  - Usar `findByIdForUpdate` en el código de P3 (`requestInfo`, reasignación del #100): lo hace P3.
  - Acceso del personal (spec 008) y categoría del catálogo (spec 009).
  - Cambios en el contrato HTTP: ningún endpoint de `incidents` cambia.

## Decisiones de diseño

1. **Bloqueo de fila, no `@Version`.** `changeStatus` corre dentro de la transacción de P3 (`StatusChangeService.apply`). Con `@Version`, el conflicto saltaría al confirmar esa transacción, fuera de `incidents`, y daría 500. Con un bloqueo de fila, la segunda petición espera a la primera, lee el estado confirmado y recibe el 409 `INVALID_STATUS_TRANSITION` que ya existe.
2. **El bloqueo vuelve a leer la fila.** Si la incidencia ya está en el contexto de persistencia de la transacción, una lectura con `@Lock(PESSIMISTIC_WRITE)` o `find(..., PESSIMISTIC_WRITE)` bloquea la fila pero devuelve el estado que ya había en memoria, sin refrescarlo (Hibernate 7.2.7; el análisis previo lo comprobó en el bytecode). Es lo que pasa en `reopen` de P3 con un ciudadano: lee con `findForCurrentUser` y después llama a `changeStatus`. Por eso la lectura con bloqueo es `entityManager.refresh(incident, LockModeType.PESSIMISTIC_WRITE)`, que siempre vuelve a leer la fila con `FOR UPDATE`.
3. **Espera máxima de 3 s.** Si se agota, la incidencia está ocupada por otra operación: se traduce, dentro de `incidents`, a `IncidentLockedException`, 409 `INCIDENT_LOCKED` ("otra operación está modificando la incidencia; vuelve a intentarlo"), nunca a un 500. Con PostgreSQL, Hibernate aplica la espera con `SET LOCAL lock_timeout`, y al agotarse llega `CannotAcquireLockException`/`LockTimeoutException`, que el manejador de `shared` convertiría en 500.
4. **`findByIdForUpdate` para P3.** `IncidentResponse findByIdForUpdate(Long id)` en la fachada, con la misma lectura con bloqueo. Exige una transacción activa (`Propagation.MANDATORY`): fuera de una transacción el bloqueo no serviría de nada. Lo pide P3 para la reasignación `ASSIGNED → ASSIGNED` (#100, decisión 13) y para "solicitar información" (`requestInfo`, que hoy lee sin bloqueo; nota del #106). Cómo usarlo: debe ser la **primera** lectura de la incidencia en la transacción, y la decisión (reasignar o no, si está en `REPORTED`) se toma con lo que devuelve; si después se llama a `changeStatus` en la misma transacción, el bloqueo ya es suyo y no espera. Con esto P3 puede cerrar sus deudas D-L9 y D-L11 (`requestInfo` y el aviso de respuesta de `lifecycle/003`, #107).
5. **Una sola lectura con bloqueo.** `changeStatus`, `findByIdForUpdate` y, si existe, `changePriority` usan el mismo método privado de `IncidentService`, sin repetirlo.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test. Los criterios 1, 2, 3 y 6 llevan `@Tag("regression")` y usan dos transacciones reales contra PostgreSQL (Testcontainers).

1. Dado una incidencia en `VALIDATED`, cuando dos transacciones llaman a la vez a `changeStatus(ASSIGNED)`, entonces una termina bien y la otra recibe `InvalidStatusTransitionException` (409). La incidencia acaba en `ASSIGNED` y su `updatedAt` cambia una sola vez.
2. Dado una incidencia en `VALIDATED`, cuando dos transacciones llaman a la vez a `changeStatus` con destinos distintos (`ASSIGNED` y `REJECTED`), entonces solo se aplica el primero que obtiene el bloqueo y el otro recibe 409.
3. **Lectura previa en la misma transacción.** Dado una incidencia en `RESOLVED` que una transacción ya ha leído (como `reopen` de P3 con `findForCurrentUser`), cuando otra transacción la cierra (`CLOSED`) y confirma mientras la primera espera el bloqueo, entonces la primera ve `CLOSED` y recibe 409 al intentar `REOPENED`.
4. Dado una incidencia bloqueada por otra transacción durante más de 3 s, cuando se llama a `changeStatus` o a `findByIdForUpdate`, entonces se lanza `IncidentLockedException`, y la API responde **409** `INCIDENT_LOCKED`, no 500.
5. Dado una transacción activa, cuando P3 llama a `findByIdForUpdate`, entonces recibe la incidencia con el estado confirmado y la fila queda bloqueada hasta el final de la transacción: otra transacción que llame a `changeStatus` o a `findByIdForUpdate` sobre la misma incidencia espera. Sin transacción activa, falla.
6. Dado una incidencia ya leída con `findById` en la misma transacción, cuando otra transacción cambia su estado y confirma, entonces `findByIdForUpdate` devuelve el estado nuevo, no el de memoria (el camino de la reasignación y de `requestInfo`).
7. Si `changePriority` está en develop: dado dos transacciones que cambian la prioridad de la misma incidencia a la vez, entonces la segunda ve la prioridad confirmada por la primera (`oldPriority` correcto). *Aplica desde la #58 (spec `lifecycle/004`): `IncidentService.changePriority` lee con `lockForUpdate` y lo cubre `IncidentLockIntegrationTest`.*
8. `ModularityTests` y `OpenApiContractTest` siguen en verde, sin cambios en `docs/api/openapi.json`.

## Contrato (ADR-0008)

Ningún endpoint de `incidents` cambia. Cambia la fachada pública:

```java
// IncidentService
IncidentResponse findByIdForUpdate(Long id);   // nuevo; exige transacción activa; 404 si no existe; 409 INCIDENT_LOCKED si se agota la espera
// changeStatus: misma firma y errores, más 409 INCIDENT_LOCKED si se agota la espera
```

Error nuevo de `incidents`, en el paquete raíz y extendiendo `DomainException`: `IncidentLockedException`, 409 `INCIDENT_LOCKED`. Lo pueden recibir los endpoints de P3 que llaman a `changeStatus` o a `findByIdForUpdate`.

## Eventos (ADR-0004)

- Publica: sin cambios.
- Consume: ninguno.

## Datos (ADR-0005)

Sin cambios de esquema: el bloqueo no necesita columnas.

## Impacto en otros módulos

- **P3 (lifecycle), revisa josejavigb:**
  - `changeStatus` mantiene la firma y los errores. Una segunda llamada simultánea espera a la primera y recibe 409 en lugar de duplicar el historial, también cuando P3 ha leído la incidencia antes (`reopen`). El #100 cuenta con este bloqueo (decisión 13).
  - `findByIdForUpdate` queda disponible para la reasignación del #100 y para `requestInfo` (endpoints del #106), como primera lectura de la incidencia en la transacción (decisión 4). Permite cerrar las deudas D-L9 y D-L11 (#107).
  - Prioridad (#109): `changePriority` también lee con el bloqueo, así que no hace falta la D-L14. *Aplica desde la #58 (spec `lifecycle/004`): `IncidentService.changePriority` lee con `lockForUpdate` y lo cubre `IncidentLockIntegrationTest`.*
  - Cierre automático (#110): usa `changeStatus` en una transacción por incidencia; una incidencia ocupada más de 3 s lanza `IncidentLockedException`, que su tarea debe tratar como el 409 de transición (ignorarla y seguir).
  - Sus endpoints pueden devolver el 409 `INCIDENT_LOCKED` nuevo.
- **P1, P4 y P5:** ninguno.

## Deuda (`docs/specs/incidents/deuda-tecnica.md`)

| ID | Cambio |
|---|---|
| D-02 | Cerrada: bloqueo de fila en `changeStatus` (decisiones 1 a 3) |
| D-07 | Cerrada: ya resuelta en develop con el consumidor y `@EnableAsync` (#77) y el registro JDBC con reenvío al arrancar (#82). "Se resuelve con": #77 y #82 |
| D-04, D-10, D-11, D-17, D-18 | Se actualizan en las specs 008 y 009 |

## Supuestos

1. `[CONFIRMADO]` `changeStatus` corre dentro de la transacción de `StatusChangeService`, y `reopen` lee la incidencia antes con `findForCurrentUser` cuando el usuario es `CITIZEN` (`StatusChangeService.java:102-105, 141`).
2. `[CONFIRMADO]` Con Hibernate 7.2.7, una lectura con bloqueo de una entidad ya gestionada no refresca su estado, y `refresh(..., PESSIMISTIC_WRITE)` sí (análisis del bytecode). `[INFERIDO]` hasta que lo demuestre el criterio 3 en ejecución.
3. `[CONFIRMADO]` Un bloqueo agotado llega como `CannotAcquireLockException`/`LockTimeoutException`, que el manejador de `shared` convierte hoy en 500; por eso se traduce dentro de `incidents`.
4. `[CONFIRMADO]` `changeStatus` no depende del usuario actual: sirve desde una tarea programada (#110).
5. `[INFERIDO]` 3 s de espera máxima: una transición normal tarda milisegundos, así que el margen es de más de 1000 veces.
6. `[CONFIRMADO]` Código del bloqueo agotado: 409 `INCIDENT_LOCKED` (decisión de Fernan, 2026-10-29).

## Preguntas abiertas

Ninguna.
