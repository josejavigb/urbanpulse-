# Plan · 006 · Detección y generación automática de candidatos a duplicados

Spec: [spec.md](spec.md)

## Pasos

### 1. Verificar la consulta geográfica y temporal en `incidents` (P2)
- **Ficheros:** `IncidentService.java`, `IncidentRepository.java`, `IncidentProximityCandidate.java`, `IncidentServiceTest.java`, `DuplicateDetectionIntegrationTest.java`.
- **Trabajo:** cubrir radio, ventana temporal, exclusión de la incidencia nueva y estados comparables, incluidos `CLOSED` y `REJECTED`.
- **Justificación de arquitectura (P2):** Se modifican `IncidentService` e `IncidentRepository` fuera del módulo `search` para permitir la consulta geoespacial y temporal de incidencias activas necesarias al calcular el score de duplicados. *Requiere revisión explícita de Fernando.*
- **Verificar:** `.\mvnw.cmd "-Dtest=IncidentServiceTest,DuplicateDetectionIntegrationTest" test`
- [x] Hecho

### 2. Verificar persistencia e idempotencia en `search` (P4)
- **Ficheros:** `domain/DuplicateCandidateRepository.java`, `domain/DuplicateCandidate.java`, `V202610311701__search_unique_duplicate_candidate_pair.sql`, `domain/DuplicateCandidateTest.java` y `domain/DuplicateCandidateRepositoryIntegrationTest.java`.
- **Trabajo:** reutilizar el modelo UUID y la migración de search/005; demostrar la consulta de existencia del par, el estado inicial `PENDING` y la restricción única del par.
- **Verificar:** `.\mvnw.cmd "-Dtest=DuplicateCandidateTest" test`
- [x] Hecho

### 3. Cerrar tests del detector y del listener
- **Ficheros:** `DuplicateDetectionService.java`, `IncidentCreatedDuplicateListener.java`, `DuplicateDetectionServiceTest.java`, nuevo `IncidentCreatedListenerFailureIntegrationTest.java`, `DuplicateDetectionIntegrationTest.java`, `UrbanContextRestartIntegrationTest.java`.
- **Trabajo:** comprobar ventana y radio solicitados, fórmula del score, que solo se consideran incidencias anteriores, evento repetido, delegación del listener y que un fallo asíncrono no revierte el alta. Usar Testcontainers/Awaitility, sin `Thread.sleep`.
- **Justificación de tests (P5):** `search` añade otro listener de `IncidentCreated`; `UrbanContextRestartIntegrationTest` filtra ahora por `listener_id` para comprobar exclusivamente la publicación de `UrbanContextListener` al recuperar el evento tras reiniciar.
- **Verificar:** `.\mvnw.cmd "-Dtest=DuplicateDetectionServiceTest,IncidentCreatedDuplicateListenerTest,DuplicateDetectionIntegrationTest,IncidentCreatedListenerFailureIntegrationTest" test`
- [x] Hecho

### 4. Consultar candidatos por incidencia
- **Ficheros:** `domain/DuplicateCandidateRepository.java`, `DuplicateSearchService.java`, `web/IncidentDuplicateController.java`, `web/SearchController.java`, `web/DuplicateDecisionRequest.java` y tests de servicio y web.
- **Trabajo:** implementar `GET /api/v1/search/duplicate-candidates/{incidentId}` con cursor, orden descendente por `similarityScore` e ID, filtro por `duplicateIncidentId`, rol `OPERATOR`, página vacía y `404 INCIDENT_NOT_FOUND`; mantener separados los endpoints manuales de search/005 y no duplicarlos en otra ruta. Organizar persistencia/dominio en `domain`, controladores en `web` y conservar las fachadas y DTO públicos en la raíz, según ADR-0003. Consolidar las pruebas duplicadas conservando sus casos.
- **Verificar:** `.\mvnw.cmd "-Dtest=DuplicateCandidateTest,DuplicateCandidateRepositoryIntegrationTest,DuplicateSearchServiceTest,SearchControllerTest,IncidentDuplicateControllerTest" test`
- [x] Hecho

### 5. Contrato, documentación y verificación final
- **Ficheros:** `docs/api/openapi.json`, `CHANGELOG.md`, esta spec y este plan.
- **Trabajo:** regenerar el contrato, registrar el cambio y comprobar cada criterio de aceptación contra sus tests.
- **Verificar:** `.\mvnw.cmd "-Dtest=OpenApiContractTest" "-DupdateSnapshot=true" test`; después `.\mvnw.cmd -B verify`.
- [x] Hecho