# Plan · 003 · Paginación de las lecturas masivas

Spec: [spec.md](spec.md)

Los tests de continuidad de otros bloques los escribe Nacho en el módulo de cada dueño (decisión de la revisión). Por eso cada paso dice qué bloque toca, para que su dueño lo revise en la PR. Los pasos 3 a 6 solo añaden tests, salvo el `maxItems` de los catálogos ajenos (paso 2), que es una línea de anotación por ruta.

## Qué cubren hoy los tests de cada ruta (2026-12-11)

| Ruta | Test de continuidad que hay | Falta |
|---|---|---|
| `/audit-logs` (P1) | `AuditLogQueryIntegrationTest.find_walksAllPagesWithoutGapsOrRepeats` (empates, última página, permisos) | nada |
| `/incidents?reporter=me` (P2) | `IncidentListIntegrationTest` (empates, última página, ámbito) | nada |
| `/incidents/{id}/comments` (P2) | `CommentIntegrationTest` (empates, última página, 404 ajeno) | nada |
| `/users` (P1) | solo página 2 sin empates | recorrido completo con empates y última página |
| `/incidents/{id}/attachments` (P2) | página 2 sin empates | empates |
| `/incidents/{id}/assignments`, `/priority-changes`, `/status-changes` (P3) | página 2 sin empates | empates |
| `/notifications` (P3) | página 2, horas distintas | empates |
| `/search/incidents` (P4) | solo servicio con *mocks* | recorrido por HTTP con datos reales, empates y última página |
| `/search/duplicate-candidates/{incidentId}` (P4) | solo que se genera el token | recorrido completo con empates de `similarityScore` y última página |

`@ArraySchema(maxItems=…)` no se usa todavía en ningún controlador.

## Pasos

### 1. Test de contrato de la regla (criterio 1) · P1

- Ficheros:
  - `src/test/java/com/urbanpulse/backend/shared/PaginationRule.java`: función pura que recibe el JSON de OpenAPI y devuelve las rutas `GET` que incumplen la regla. Una ruta incumple si responde una lista (array o `items`) que no es `CursorPage`, no está en las excepciones y, si es un catálogo, no declara `maxItems`. Las excepciones llevan su motivo:
    - catálogo cerrado: `/categories`, `/departments`, `/search/districts`, `/priority-suggestions`, `/departments/{id}/teams`, `/departments/{id}/technicians`;
    - ADR-0016: `/search/map-incidents`;
    - temporal, con enlace a su issue: `/search/duplicates/{incidentId}`.
  - `PaginationRuleTest` (unitario, con un JSON de ejemplo): una ruta nueva que devuelve una lista sin paginar falla, una `CursorPage` pasa, un catálogo sin `maxItems` falla y uno con él pasa.
  - `PaginationContractTest` (`@SpringBootTest`, como `OpenApiContractTest`): aplica `PaginationRule` a `/v3/api-docs` real y espera cero incumplimientos.
- Verificar: `./mvnw -Dtest='PaginationRuleTest,PaginationContractTest' test`. `PaginationContractTest` falla en este paso (faltan los `maxItems`) y pasa en el siguiente.
- [x] Hecho

### 2. `maxItems` de los catálogos (criterio 3) · P1, más una línea en P3 y en P4

- Ficheros: `@ArraySchema(maxItems = N, schema = @Schema(...))` en los métodos de los controladores, con el motivo en la descripción:
  - P1: `CategoryController` (100), `DepartmentController` (50 departamentos; 50 equipos y 200 técnicos de un departamento);
  - P4, una línea: el de `/search/districts` (20);
  - P3, una línea: el de `/priority-suggestions` (100).
  - Se regenera `docs/api/openapi.json`.
- Test que lo demuestra: `PaginationContractTest` en verde y `OpenApiContractTest` con la instantánea regenerada.
- Verificar: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test && ./mvnw -Dtest='OpenApiContractTest,PaginationContractTest' test`
- [x] Hecho

### 3. `/users` (criterio 2) · P1

- Ficheros: `TechnicianDepartmentsIntegrationTest` o un test nuevo `StaffListPaginationIntegrationTest`: varias cuentas de personal con el mismo `createdAt`, recorrido completo con `pageSize=2` y sin repetir ni perder ninguna, y la última página con `nextPageToken` nulo.
- Verificar: `./mvnw -Dtest=StaffListPaginationIntegrationTest test`
- [x] Hecho

### 4. Adjuntos (criterio 2) · P2, revisa Fernando

- Ficheros: `AttachmentIntegrationTest`, un caso nuevo con adjuntos de igual `createdAt` (fijado por SQL en el test) y recorrido completo con `pageSize=1`.
- Verificar: `./mvnw -Dtest=AttachmentIntegrationTest test`
- [x] Hecho

### 5. Historiales y avisos (criterio 2) · P3, revisa José

- Ficheros: `AssignmentIntegrationTest`, `PriorityIntegrationTest`, `StatusChangeIntegrationTest` y `NotificationIntegrationTest`, un caso nuevo en cada uno con filas de igual `createdAt` (fijado por SQL) y recorrido completo, ordenado por `id` dentro del empate y con la última página nula.
- Verificar: `./mvnw -Dtest='AssignmentIntegrationTest,PriorityIntegrationTest,StatusChangeIntegrationTest,NotificationIntegrationTest' test`
- [x] Hecho

### 6. Bandeja y candidatos a duplicado (criterio 2) · P4, revisa Javi

- Ficheros:
  - `StaffInboxPaginationIntegrationTest` (nuevo, Testcontainers, por HTTP con un operador real): incidencias con la misma prioridad y el mismo `createdAt`, recorrido completo con `pageSize=2` en el orden por defecto, sin repetir ni perder ninguna, y la última página nula;
  - `DuplicateCandidatePaginationIntegrationTest` (nuevo): candidatos con el mismo `similarityScore`, recorrido completo.
- Verificar: `./mvnw -Dtest='StaffInboxPaginationIntegrationTest,DuplicateCandidatePaginationIntegrationTest' test`
- [x] Hecho

### 7. Inventario, issue de P4 y cierre (criterios 4 y 5)

- Ficheros:
  - `docs/api/README.md`: la regla, la tabla de excepciones y cómo añadir un listado;
  - `CHANGELOG.md`;
  - la spec a `estado: implementada`, con la nota de D-L8 (#229): lectura interna sin paginar, pendiente de la medición de José, sin cambios.
  - El texto de la issue de Javi para paginar `/search/duplicates/{incidentId}` se le pasa a Nacho, y su número va en la excepción temporal de `PaginationRule`.
- Verificar: `./mvnw -B verify`
- [x] Hecho

## Tests de continuidad añadidos (pasos 3 a 6)

`StaffListPaginationIntegrationTest`, `AttachmentIntegrationTest`, `AssignmentIntegrationTest`, `PriorityIntegrationTest`, `StatusChangeIntegrationTest`, `NotificationIntegrationTest`, `StaffInboxPaginationIntegrationTest` y `DuplicateCandidatePaginationIntegrationTest`: un método `paginacion_…` en cada uno, con filas empatadas y recorrido completo. Ninguno encontró un fallo real de paginación.

## Verificación final

- [ ] `./mvnw -B verify` en verde
- [ ] Criterio 1 → `PaginationRuleTest` y `PaginationContractTest`; criterio 2 → la tabla de arriba con todas las filas cubiertas (pasos 3 a 6); criterio 3 → `OpenApiContractTest`; criterios 4 y 5 → paso 7
- [ ] `docs/api/openapi.json` regenerado (solo `maxItems` y descripciones)

## ¿Qué haría fallar esto?

- **springdoc pone `maxItems` en otro sitio del esquema** → `PaginationRule` lo busca donde salga en `/v3/api-docs` real; se ve en el paso 2.
- **Un empate en el orden que el cursor no desempata** → el test del paso que toque saldrá en rojo. Eso sería un fallo real del dueño: se para y se le avisa, sin cambiar su código en esta PR.
- **Forzar el mismo `createdAt`** se hace con un `UPDATE` por SQL en el test, como ya hacen otros tests de integración.

## Riesgos y notas

- Toca tests de P2, P3 y P4, y una anotación en un controlador de P3 y otro de P4. Se declara en la PR y se pide revisión a Fernando, José y Javi.
- Si algún dueño tiene una PR abierta sobre el mismo test, puede haber conflictos; se resuelven al integrar.
