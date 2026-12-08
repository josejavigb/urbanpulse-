# Plan de la spec 017 · Alta de incidencias auditada, medida y solo para ciudadanos

**Estado** Implementación y verificación local completas en `feature/incident-creation-audit-and-metrics`. Entrega conjunta para #321, #322, #310 y D-I6.

## Decisiones revisadas con Fernando el 8 de diciembre de 2026

1. El alta se limita al ciudadano que comunica su propia incidencia según incidents/003. La delegación telefónica tendría su propio alcance y definiría por separado el actor y el reportante.
2. La implementación empezará cuando #320 esté integrada en develop. La matriz y las regresiones se comprobarán con AUDITOR real. D-I6 se cerrará en la deuda de identity una vez verificadas las operaciones de alta y contribución.

## Base verificada

| Dependencia | Estado y efecto sobre la entrega |
|---|---|
| #321, #322 y #310 | Issues abiertas. Comparten IncidentService.create y piden una entrega conjunta. #321 define la auditoría con AuditableAction y #322 el campo nullable categoryId. #310 exige contar el commit y mostrar su ritmo en Grafana. |
| #320 y D-I6 | Integrada en `28e9e45`. Añade el rol `AUDITOR`, registra D-I6 y proporciona la vista de acceso denegado que usa el frontend. |
| #319 | Integrada en 8c47d39. Especifica el proyector de indicadores y asigna categoryId a esta PR en Q-1. El proyector de #245 tiene su propia entrega. |
| #324 | Integrada en `4387e0d`. Están disponibles las revisiones de los ADR-0021, 0027 y 0028. |
| #316 | Integrada en `44cbdc3`. El contador de lifecycle usa `afterCommit` y su panel se conserva en `monolith.json`. |
| #313 | Integrada en 905078f. AttachmentService.prepare centraliza permisos y estados de los dos modos de subida. AttachmentService.findUpload consulta por uploaderId, incidentId y clave. Verificar la cabecera opcional, 201/202, repetición y privacidad del GET. |

La rama avanzó por `fast-forward` hasta `origin/develop` en `28e9e45`. El hash de `spec.md` y el de `plan.md` se mantuvieron durante ese avance. Los números de criterios de los pasos corresponden a [la spec 017](spec.md). Los comandos Maven se ejecutan desde la raíz con Java 17 y Docker disponible.

## 0. Confirmar la base tras #320

- **Criterios 7–11.** Obtener la revisión de integración de #320 y verificar que contiene Role.AUDITOR, D-I6, la ruta /audit-logs y la vista de acceso denegado. Reevaluar el estado de #324 y el archivo compartido con #316. Usar la versión de develop que incorpore #320 y conservar la spec y este plan local.
- **Archivos a contrastar.** AGENTS.md, docs/specs/identity/deuda-tecnica.md, identity/Role.java, frontend/src/app/access.ts, frontend/src/app/guards.tsx, observability/grafana/dashboards/monolith.json y los ADR-0021/0027/0028.
- **Prueba y comando.** Desde PowerShell, ejecutar las siguientes comprobaciones y comparar el hash de la spec antes y después del avance.

~~~powershell
$spec = 'docs/specs/incidents/017-alta-auditada-y-medida/spec.md'
$specHash = (Get-FileHash -LiteralPath $spec).Hash
git fetch origin
$auditorPr = gh pr view 320 --repo josejavigb/urbanpulse- --json state,mergeCommit | ConvertFrom-Json
if ($auditorPr.state -ne 'MERGED') { throw 'Falta integrar #320' }
git merge-base --is-ancestor $auditorPr.mergeCommit.oid origin/develop
if ($LASTEXITCODE -ne 0) { throw '#320 todavía no está en origin/develop' }
gh pr view 324 --repo josejavigb/urbanpulse- --json state,mergeCommit
gh pr view 316 --repo josejavigb/urbanpulse- --json state,mergeCommit
git grep -n AUDITOR origin/develop -- src/main/java/com/urbanpulse/backend/identity/Role.java
git grep -n D-I6 origin/develop -- docs/specs/identity/deuda-tecnica.md
~~~

- **Resultado esperado.** #320 fusionada, su commit de integración es ancestro de origin/develop y ambas comprobaciones encuentran el cambio. Solo entonces avanzar la rama con git merge --ff-only origin/develop y comprobar que el hash de la spec sigue siendo $specHash. El trabajo de código requiere también la aprobación de este plan.

## 1. Autorizar únicamente el alta ciudadana

- **Criterios 1 y 7.** En IncidentService.create exigir CITIZEN mediante CurrentUserService al entrar, antes de consultar el catálogo, guardar, publicar o registrar la métrica. Tomar el actor autenticado de la sesión.
- **Archivos.** IncidentService.java, IncidentServiceTest.java, IncidentControllerTest.java e IncidentApiIntegrationTest.java de incidents. Ampliar AuditorRoleIntegrationTest.java de identity con peticiones de alta autenticadas. En lifecycle, usar un ciudadano para preparar las incidencias de AssignmentIntegrationTest.java, AutoCloseIntegrationTest.java, PriorityIntegrationTest.java y PrioritySuggestionIntegrationTest.java. El actor original se mantiene para la acción probada.
- **Prueba y comando.** Peticiones válidas con los cinco roles y sin sesión. Comprobar que la denegación precede al catálogo y que se mantiene la validación del alta ciudadana. En PowerShell, ejecutar `.\mvnw.cmd '-Dtest=IncidentServiceTest,IncidentControllerTest,IncidentApiIntegrationTest,AuditorRoleIntegrationTest' test`.
- **Resultado esperado.** Ciudadano 201 con Location y datos persistidos, sin sesión 401, y operador, técnico, administrador y auditor real 403 FORBIDDEN. El alta denegada deja intactas la persistencia y las publicaciones. El paso 4 extiende la prueba al contador.

## 2. Añadir la categoría al evento y verificar la reentrega

- **Criterios 3 y 4.** Añadir Long categoryId al final de IncidentCreated, tomado de la incidencia guardada, con el mismo UUID y demás atributos.
- **Archivos.** IncidentCreated.java, IncidentService.java, IncidentCreatedEventIntegrationTest.java e IncidentCreatedLegacyEventIntegrationTest.java. Ajustar los constructores hallados con rg en las pruebas de search y urbancontext, incluidos IncidentCreatedDuplicateListenerTest.java, DuplicateDetectionServiceTest.java, ContextResolverTest.java y UrbanContextRestartIntegrationTest.java. P4 y P5 revisan sus propios cambios.
- **Prueba y comando.** Probar categoría activa, ausente e inválida. Con PostgreSQL, extender la prueba de reentrega para quitar únicamente categoryId de publicaciones persistidas que tengan tanto categoría como UUID y comprobar que conservan el UUID. Mantener el escenario existente sin incidentUuid y esperar la finalización de todos los listeners reales. En PowerShell, ejecutar `.\mvnw.cmd '-Dtest=IncidentCreatedEventIntegrationTest,IncidentCreatedLegacyEventIntegrationTest,IncidentCreatedDuplicateListenerTest,DuplicateDetectionServiceTest,ContextResolverTest,UrbanContextRestartIntegrationTest,ModularityTests' test`.
- **Resultado esperado.** Se emite la categoría persistida o null. La categoría inválida conserva el error actual y no registra efectos del alta. Los dos formatos históricos se deserializan y se completan sin duplicar la proyección de contexto.

## 3. Auditar el alta confirmada

- **Criterios 1 y 2.** Publicar AuditableAction.of en la misma transacción del alta, con INCIDENT_CREATED, recurso INCIDENT, ID numérico persistido, actor y createdAt guardado. El detalle se limita al origen y al ID de categoría o «sin categoría». El listener existente de identity proyecta después del commit y deduplica por eventId.
- **Archivos.** IncidentService.java, IncidentServiceTest.java y nueva IncidentCreationAuditIntegrationTest.java en incidents. Usar AuditLogListenerIntegrationTest.java de identity como referencia para las transacciones y la deduplicación. AssignmentIntegrationTest.java y PriorityIntegrationTest.java esperan también la entrada del alta que prepara cada caso y siguen verificando las entradas de la operación probada.
- **Prueba y comando.** En Testcontainers, probar que la fila de auditoría aún no existe dentro de la transacción y aparece tras el commit con Awaitility. Consultar GET /api/v1/audit-logs?resourceType=INCIDENT&resourceId=<id> con administrador y buscar la acción. Reentregar el mismo evento con su eventId original. En otro caso forzar rollback con TransactionTemplate después de guardar y comprobar, fuera de la transacción, la ausencia de la incidencia, de las publicaciones de ambos tipos y de la fila de auditoría, acotadas al ID obtenido. En PowerShell, ejecutar `.\mvnw.cmd '-Dtest=IncidentServiceTest,IncidentCreationAuditIntegrationTest,AuditLogListenerIntegrationTest' test`.
- **Resultado esperado.** El 201 confirma el alta. El administrador ve una sola fila después del procesamiento, con los campos y el detalle acordados. El rollback no deja efectos persistidos. El paso 6 verifica la etiqueta en la tabla.

## 4. Contar altas confirmadas y verificar el panel

- **Criterios 2, 5 y 6.** Añadir IncidentCreationMetrics.java en incidents/metrics y registrar un contador por GPS, MAP y MANUAL con la única etiqueta location_source. Registrar una sincronización de transacción al crear y contar en afterCommit. Comprobar transacción real y sincronización activa. El panel «Incidencias creadas por minuto» agrega todas las series con sum(rate(incidents_creation_total{job="backend"}[$__rate_interval])) * 60 y conserva la ausencia de datos.
- **Archivos.** IncidentService.java, incidents/metrics/IncidentCreationMetrics.java, pruebas nuevas IncidentCreationMetricsTest.java e IncidentCreationMetricsIntegrationTest.java, IncidentCreatedLegacyEventIntegrationTest.java y observability/grafana/dashboards/monolith.json. El dashboard requiere revisión de observabilidad.
- **Prueba y comando.** Comparar deltas de las tres series sobre el mismo MeterRegistry dentro y fuera de la transacción, para altas válidas, rechazo, rollback y reentrega. Con puertos aleatorios, verificar incidents_creation_total en /actuator/prometheus del puerto de gestión y los tres valores de etiqueta. Usar el patrón de ManagementEndpointsIntegrationTest.java. En PowerShell, ejecutar `.\mvnw.cmd '-Dtest=IncidentCreationMetricsTest,IncidentCreationMetricsIntegrationTest,IncidentCreatedLegacyEventIntegrationTest,ManagementEndpointsIntegrationTest' test`.
- **Verificación del panel en PowerShell.** Con el entorno local de docs/development.md, iniciar la pila y generar altas durante varios scrapes.

~~~powershell
docker compose --profile app --profile observability up -d --build
$panel = (Get-Content -Raw -LiteralPath 'observability/grafana/dashboards/monolith.json' |
    ConvertFrom-Json).panels | Where-Object { $_.title -eq 'Incidencias creadas por minuto' }
if (@($panel).Count -ne 1 -or $panel.targets[0].expr -match 'vector\(0\)') { throw 'Panel inválido' }
$query = [Uri]::EscapeDataString('sum(rate(incidents_creation_total{job="backend"}[5m])) * 60')
(Invoke-RestMethod "http://127.0.0.1:9090/api/v1/query?query=$query").data.result
~~~

- **Resultado esperado.** Cada commit suma uno únicamente a su origen. Rechazo, rollback y reentrega suman cero. Tras varios scrapes con altas, Grafana muestra actividad por minuto y un intervalo sin muestras conserva «Sin datos». El job observability verifica la configuración en CI.

## 5. Alinear contribución y proteger la consulta de subidas

- **Criterios 8 y 9.** Ajustar IncidentService.findForContribution para permitir al ciudadano propietario y conservar la contribución efectiva de operador y técnico. Aplicar 403 al rol de solo lectura ante una incidencia histórica propia y al administrador ante una incidencia existente. Mantener 404 de privacidad del ciudadano y los bloqueos por estado final. Reutilizar AttachmentService.prepare para los dos POST de adjuntos y conservar el GET independiente por autor de la operación.
- **Archivos.** IncidentService.java, IncidentServiceTest.java, CommentIntegrationTest.java, AttachmentIntegrationTest.java y AttachmentUploadIntegrationTest.java. Revisar CommentService.java, AttachmentService.java y AttachmentController.java para confirmar los puntos de entrada y el contrato de consulta.
- **Prueba y comando.** Comentar y subir con y sin clave como ciudadano propio, ciudadano ajeno, operador, técnico, administrador y auditor autor histórico. Consultar las operaciones creadas por ciudadano, operador y técnico con su autor, otro usuario, clave ausente y sesión ausente. Conservar pruebas de 201, 202, respuestas de estado y repetición con la misma clave. En PowerShell, ejecutar `.\mvnw.cmd '-Dtest=IncidentServiceTest,CommentIntegrationTest,AttachmentIntegrationTest,AttachmentUploadIntegrationTest,AttachmentServiceIdempotentUploadTest,AttachmentControllerTest' test`.
- **Resultado esperado.** Coinciden los permisos de comentario y ambos caminos de subida. Se mantiene la lectura de la operación para su autor. Clave ajena e inexistente responden con el mismo 404 ATTACHMENT_UPLOAD_NOT_FOUND. La consulta conserva filas y objetos, y repetir la subida mantiene su contrato de idempotencia.

## 6. Alinear navegación, detalle y auditoría en el frontend

- **Criterios 1 y 10.** Dejar /incidents/new y «Nueva» para CITIZEN mediante access.ts y TopNav.tsx. Usar el acceso denegado de #320 en entradas directas. Alinear canContribute en IncidentDetailPage.tsx respetando la ficha de intervención del técnico. Añadir «Incidencia creada» a adminMessages.ts.
- **Archivos.** frontend/src/app/access.ts, TopNav.tsx y navigation.test.tsx, NewIncidentPage.test.tsx, IncidentDetailPage.tsx y sus pruebas, IncidentInterventionPage.test.tsx, frontend/src/features/identity/admin/adminMessages.ts y AuditLogPage.test.tsx. Actualizar frontend/README.md y la tabla de docs/specs/frontend/001-base-del-frontend/spec.md.
- **Prueba y comando.** Probar la entrada desde «Nueva» para ciudadano, el acceso directo por los cuatro roles restantes, la denegación sin pérdida de sesión, la navegación de mapa de #304, el detalle de administrador autor histórico, el auditor sin acceso al detalle, los formularios del ciudadano propietario y la ficha del técnico. Verificar la etiqueta en la ruta de auditoría integrada. Desde frontend en PowerShell, ejecutar `npm.cmd test -- navigation.test.tsx NewIncidentPage.test.tsx IncidentDetailPage.test.tsx IncidentInterventionPage.test.tsx AuditLogPage.test.tsx`.
- **Resultado esperado.** El enlace y el formulario de alta están disponibles para el ciudadano. Los demás roles ven la denegación vigente al acceder directamente. Los formularios de contribución y el nombre de la acción coinciden con la matriz de permisos y la auditoría.

## 7. Verificar el contrato y cerrar la entrega conjunta

- **Criterio 11.** Documentar el 403 del alta en IncidentController.java y regenerar docs/api/openapi.json. Confirmar que el GET de subidas conserva su contrato. Registrar la evidencia de los once criterios en este plan durante la implementación, resolver D-I6 en docs/specs/identity/deuda-tecnica.md con referencia a incidents/017 y actualizar CHANGELOG.md.
- **Archivos.** IncidentController.java, docs/api/openapi.json, docs/specs/identity/deuda-tecnica.md, CHANGELOG.md, spec.md y plan.md. La revisión de D-I6 corresponde también a P1.
- **Prueba y comandos en PowerShell.**

~~~powershell
.\mvnw.cmd '-Dtest=OpenApiContractTest' '-DupdateSnapshot=true' test
.\mvnw.cmd '-Dtest=OpenApiContractTest,ModularityTests' test
.\mvnw.cmd -B verify
Push-Location frontend
try {
    npm.cmd ci
    npm.cmd run lint
    npm.cmd run build
    npm.cmd test
} finally {
    Pop-Location
}
~~~

- **Resultado esperado.** El contrato refleja el 403 y conserva las rutas y formas de respuesta previstas. Suites, modularidad y observability en verde. Tras la autorización de publicación, una PR con `Closes #321`, `Closes #322` y `Closes #310`, referencia a D-I6, #320 y #319, y revisiones de los módulos afectados. Usar @fernan92005 y mensajes de commit en inglés conforme a AGENTS.md.

## Resultados de la implementación

El cliente Prometheus elimina el sufijo reservado `.created`. La primera comprobación contra Actuator recibió `incidents_total`. Se usó `incidents.creation` en Micrometer y `incidents_creation_total` en el panel para identificar el contador de altas de forma inequívoca. [Guía de migración de Micrometer](https://github.com/micrometer-metrics/micrometer/wiki/1.13-Migration-Guide#invalid-meter-suffixes).

La prueba dirigida final de backend pasó 245 tests, sin fallos, errores ni omisiones. Agrupó los criterios en una sola ejecución en PowerShell.

~~~powershell
$tests = 'IncidentServiceTest,IncidentControllerTest,IncidentApiIntegrationTest,IncidentCreatedEventIntegrationTest,IncidentCreatedLegacyEventIntegrationTest,IncidentCreationAuditIntegrationTest,IncidentCreationMetricsTest,IncidentCreationMetricsIntegrationTest,ManagementEndpointsIntegrationTest,AuditLogListenerIntegrationTest,AuditorRoleIntegrationTest,AttachmentUploadIntegrationTest,CommentIntegrationTest,AttachmentIntegrationTest,AttachmentServiceIdempotentUploadTest,AttachmentControllerTest,IncidentCreatedDuplicateListenerTest,DuplicateDetectionServiceTest,ContextResolverTest,UrbanContextRestartIntegrationTest,OpenApiContractTest,ModularityTests'
.\mvnw.cmd -B "-Dtest=$tests" test
~~~

| Criterios | Prueba y resultado |
|---|---|
| Paso 0 | `git fetch origin`, `gh pr view 320 --json state,mergeCommit`, `git merge-base --is-ancestor 28e9e45 origin/develop` y avance rápido a `28e9e45` correctos. Los hashes de la spec y el plan coincidieron antes y después del avance. |
| 1, 2 | `IncidentCreationAuditIntegrationTest` verificó la proyección tras commit, una sola fila al reentregar y ausencia de incidencia, publicaciones, auditoría y métrica tras rollback. La consulta HTTP real devolvió una entrada por alta para administrador y auditor. |
| 3, 4 | `IncidentApiIntegrationTest` y `IncidentCreatedEventIntegrationTest` verificaron el evento con categoría y sin ella. `IncidentCreatedLegacyEventIntegrationTest` completó ambos formatos históricos y conservó una única proyección de contexto. |
| 5, 6 | En una pila local aislada se hicieron tres `POST /api/v1/incidents`, uno por origen. `Invoke-WebRequest http://127.0.0.1:18418/actuator/prometheus` comprobó el +1 por origen en el puerto de gestión. `Invoke-RestMethod` verificó a través de `/api/datasources/proxy/uid/{uid}/api/v1/query` de Grafana en el puerto 13017 una tasa positiva y una respuesta sin serie antes del intervalo con datos. `promtool check config` validó 11 reglas, `promtool test rules` pasó y se comprobaron los perfiles de Compose y la ausencia de `vector(0)`. |
| 7 | `AuditorRoleIntegrationTest` verificó 401 sin sesión, cuatro respuestas 403 con roles distintos de ciudadano y ausencia de nuevas incidencias y cambios al contador. Los cuatro 403 también se reprodujeron con cuentas reales del perfil local `dev`. |
| 8, 9 | `AuditorRoleIntegrationTest` verificó los 403 para dueño histórico con solo lectura. `CommentIntegrationTest`, `AttachmentIntegrationTest` y `AttachmentUploadIntegrationTest` pasaron con contribución, idempotencia y consulta por autor de la subida. |
| 10 | Desde `frontend/`, `npm test -- --maxWorkers=2 navigation.test.tsx NewIncidentPage.test.tsx IncidentDetailPage.test.tsx IncidentInterventionPage.test.tsx AuditLogPage.test.tsx` pasó 168 tests. `npm ci`, `npm run lint`, `npm run build` y `npm test -- --maxWorkers=2` pasaron con Node 22. La suite completa ejecutó 708 tests en 62 archivos. Se repitió `npm run build` con la instantánea definitiva y pasaron los 97 tests de los scripts de demo y capacidad del workflow. |
| 11 | `.\mvnw.cmd '-Dtest=OpenApiContractTest,IncidentCreationMetricsTest' '-DupdateSnapshot=true' test` regeneró OpenAPI y pasó 3 tests. El diff del contrato añade únicamente el 403 del alta. La ejecución dirigida posterior pasó `OpenApiContractTest` sin regeneración y `ModularityTests`. La primera ejecución de `verify` detectó 18 fallos de pruebas de lifecycle relacionados con los roles de preparación y con la nueva entrada de auditoría. Tras ajustar esos casos, `.\mvnw.cmd -B '-Dtest=AssignmentIntegrationTest,AutoCloseIntegrationTest,PriorityIntegrationTest,PrioritySuggestionIntegrationTest' test` pasó 69 tests sin fallos, errores ni omisiones. La segunda ejecución de `.\mvnw.cmd -B verify` terminó en `BUILD SUCCESS`. Pasaron 2153 tests sin fallos, errores ni omisiones, y Maven empaquetó el backend. |

## Referencias

[#321](https://github.com/josejavigb/urbanpulse-/issues/321) · [#322](https://github.com/josejavigb/urbanpulse-/issues/322) · [#310](https://github.com/josejavigb/urbanpulse-/issues/310) · [#320](https://github.com/josejavigb/urbanpulse-/pull/320) · [#319](https://github.com/josejavigb/urbanpulse-/pull/319) · [#324](https://github.com/josejavigb/urbanpulse-/pull/324) · [#316](https://github.com/josejavigb/urbanpulse-/pull/316) · [#313](https://github.com/josejavigb/urbanpulse-/pull/313)
