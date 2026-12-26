# Plan · 009 · Adaptación del mapa a develop

## Ampliación de auditoría · etapa 4

Acuerdo de #360: columna UUID nullable, sin backfill ni lectura de P2. Pasos:

1. Migración nueva de P5 y propiedad inmutable en `UrbanContext`; incorporar el UUID al insert idempotente desde `IncidentCreated`.
2. Lectura interna desde `UrbanContextService` y `withIncident` condicional al publicar la selección cambiada, en su transacción.
3. Tests unitarios/integración: UUID correcto, legado null, reenvíos sin sobrescritura, repetición sin auditoría nueva, rollback/concurrencia y recuperación con el registro actualizado por #363.
4. Verificar `UrbanContext*Test`, modularidad, OpenAPI sin regenerar y suite completa. Sin cambios en identity/incidents/lifecycle ni el contrato de un servicio futuro.
5. Revisión de #371: retirar el overload de repositorio que solo usaban fixtures. En `search/StaffIncidentInboxIntegrationTest` cambiar únicamente la preparación a `insertIfAbsent(id, snapshot, null)`, conservando el caso legacy sin UUID y todas sus aserciones. Integración mínima comunicada a Javier para revisión; sin cambios productivos de P4. Verificar ese test junto con contexto, auditoría, contrato y modularidad.

Issue #78. Preparación inicial desde 7338e41 y actualización contra develop
38b45fc tras integrar #82/#85 y atender la revisión. No crear PR exclusivamente documentales.

- [x] Recuperar únicamente código propio de #90, sin su rama temporal ni commits P1.
- [x] Separar el servicio de operador; requireAnyRole y ForbiddenException comunes.
- [x] Emitir AuditableAction solo si cambia la selección, en la misma transacción.
- [x] Tests unitarios del servicio y HTTP/JWT/auditoría por API pública: 26 pruebas
  focalizadas incluidas fronteras, sin fallos ni errores.
- [x] Usar el OpenAPI general, sin cambiar rutas/esquemas ajenos; generar tipos P5.
- [x] Mantener contenedor, mapa Málaga y entrada propia sin tocar navegación ajena.
- [x] Verificar suites completas, tipos reproducibles, lint/builds y navegador.
- [x] Con #82/#85 ya en develop, completar la verificación de esta rama actualizada.
- [x] Publicar la PR funcional #116 contra develop para revisión; sin merges automáticos.

Comandos: ./mvnw -B verify; ./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test;
cd frontend && npm run generate:urban-context && npm run test:urban-context &&
npm run lint && npm run build && npm run build:urban-context.

La evidencia previa de #90 es histórica, no sustituye esta verificación.

## Evidencia nueva de esta preparación

- 884 pruebas backend, 0 fallos, 0 errores, 0 omitidas; BUILD SUCCESS.
- 23 pruebas UI, lint, build principal y build P5 en verde.
- El contrato general conserva todas las rutas/esquemas previos y añade solo P5;
  OpenApiContractTest pasa sin regeneración durante la suite completa.
- Segunda generación de tipos idéntica por hash, sin otro snapshot mantenido.
- Chromium 1440 px y 360 px, JWT real, consulta y selección persistida, auditoría
  visible por API pública (una entrada incluso tras repetir la selección), dos
  marcadores, Ver Málaga, sin errores JS ni overflow ni token en URL/almacenamiento.
- Fixture sintética en PostgreSQL desechable y teselas abortadas deliberadamente:
  se verifica la alternativa de lista/coordenadas, no datos ni mapa base reales.
- Esta evidencia inicial precede a la integración de #82/#85; la verificación
  actualizada se registra abajo. El montaje final en sesión/navegación se coordina
  con sus responsables.

## Actualización contra develop 33adafa

- #82 y #85 integradas y aprobadas por el equipo; no se fusiona ninguna PR aquí.
- Conflictos limitados a CHANGELOG (entradas conservadas) y OpenAPI (regenerado
  con OpenApiContractTest). Todas las rutas y esquemas previos siguen idénticos.
- El test web usa UrbanContextConflictException real, disponible tras #85.
- UrbanContextOperatorConcurrencyTest verifica selección protegida concurrente
  (un éxito, un 409 y una auditoría con el actor correcto) y rollback exterior
  sin selección, auditoría ni publicación pendiente; PostgreSQL/eventos reales.
- 23 pruebas UI, lint y ambos builds pasan sobre esta base.
- 21 pruebas focalizadas y suite completa: **995 pruebas, 0 fallos, 0 errores,
  0 omitidas; BUILD SUCCESS**, Java 17 y PostgreSQL 16 Testcontainers. Incluye
  OpenApiContractTest y ModularityTests. Segunda generación de tipos idéntica.
- Verificaciones externas aplazadas: datos municipales reales y teselas OSM.

## Ajustes de revisión de Ignacio (30/10)

- Auditoría con resourceType INCIDENT, conservando acción e id de incidencia.
- Resolver currentUserId una vez tras requireAnyRole y antes de acceder al contexto.
- Regresión: si falla la identidad no se lee, guarda ni publica ningún evento.
- Adaptar filtros de pruebas de auditoría, concurrencia y rollback, sin tocar P1.
- Actualizar con develop vigente y regenerar OpenAPI si hay conflicto; verificar
  que rutas/esquemas ajenos se conservan. Suite focalizada y completa antes del push.
- Verificación sobre develop 38b45fc: 17 pruebas focalizadas y **1044 pruebas
  completas, 0 fallos, 0 errores, 0 omitidas; BUILD SUCCESS**. La regresión fue
  roja antes del arreglo (3 fallos de 7) y verde después. 23 UI, lint, tipos y
  ambos builds correctos; OpenAPI sin edición ni regeneración, comprobado por test.
