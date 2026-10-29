# Plan · 008 · Acceso del personal a incidencias, adjuntos y comentarios

Spec: [spec.md](spec.md) · Issue: **#112** (`Closes #112`) · Rama: `feature/incidents-staff-access` (sobre `feature/incidents-status-lock`, PR #114, spec 007)

## Contexto

Hasta ahora el detalle, los adjuntos y los comentarios eran solo del dueño (D-10, D-11 y D-18), porque no había roles. Desde `identity/005` los hay. Esta spec:
- abre la lectura al personal (`OPERATOR`, `TECHNICIAN` y `ADMIN`) y las aportaciones a `OPERATOR` y `TECHNICIAN`;
- mantiene el 404 para el ciudadano en lo ajeno;
- da 403 al `ADMIN` que intenta aportar;
- declara el `201` de los tres `POST` en OpenAPI;
- renombra el método del controlador del detalle.

No hay cambios de esquema, de DTO ni de eventos.

## Hechos comprobados (Explore A, B y C)

- **Spec:** `aprobada`, sin ningún `[PENDIENTE]`. La rama incluye la 007 (`9f03978`). No se toca nada de ella.

**Acceso hoy:**
- `IncidentService.findForCurrentUser` (`IncidentService.java:72-82`) compara `reporterId` con `currentUserId()`. Si no coinciden: 404 `INCIDENT_NOT_FOUND` y `log.warn("Acceso denegado a la incidencia {} para el usuario {}")`.
- `AttachmentService.upload`, `AttachmentService.findForIncident`, `CommentService.add` y `CommentService.findForIncident` delegan en `findForCurrentUser`.
- `AttachmentService.loadContent` (`:115-132`) lee `IncidentRepository` directamente. Si deniega: 404 `ATTACHMENT_NOT_FOUND` y su propio log.
- Nadie en `incidents` usa roles.

**`identity` (API pública):**
- `CurrentUserService.currentUserRoles()` devuelve un `Set<Role>`.
- `ForbiddenException()` es el 403 común (`FORBIDDEN`) y extiende `DomainException`.
- `incidents → identity` está permitido (ADR-0003).
- No hay una constante "roles de personal" reutilizable: se define en `incidents`.

**P3:**
- Solo llama a `findForCurrentUser` si el rol contiene `CITIZEN` (`StatusChangeService.java:105, 121`).
- `StatusChangeIntegrationTest` usa el `IncidentService` real, con `asUser(id, role)`, y prueba el 404 de un `CITIZEN` en lo ajeno (`:241-254, 324-339`). Debe seguir en verde: criterio 16.
- `NotificationListener.on(CommentAdded)` ya ignora los comentarios que no son del dueño.

**Tests:**
- Sin configurar, `currentUserRoles()` devuelve `[]`. Si la regla **concede** solo cuando hay un rol de personal, todos los tests actuales siguen tratando al usuario como ciudadano y no hay que tocarlos. Lo contrario (`!contains(CITIZEN)`) daría acceso a cualquiera.
- `requireAnyRole` no hace nada en un mock. Por eso el 403 se lanza directamente con `ForbiddenException`.

**Contrato (springdoc 3.0.3, swagger-annotations 2.2.47):**
- Sin anotaciones, springdoc documenta `"200"` (`GenericResponseService.evaluateResponseStatus`).
- `@ApiResponse(responseCode = "201")` sin `content` sustituye el `200` y conserva `*/*` con el `$ref` del cuerpo. Es solo metadato: Spring MVC no lo lee.
- `@ResponseStatus(CREATED)` también funcionaría, pero es un patrón nuevo en un proyecto que evita `@ResponseStatus`.
- `OpenApiContractTest` compara en modo `STRICT`. Se regenera con `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`.

**Usuarios de ejemplo (perfil `dev`):** `ciudadano@`, `operador@`, `tecnico@` y `admin@urbanpulse.dev`, todos con la contraseña `urbanpulse-dev`. Login con `POST /api/v1/auth/login`, que devuelve `accessToken` (`docs/deployment.md:42-61`).

## Diseño

```java
// IncidentService
private static final Set<Role> STAFF = EnumSet.of(Role.OPERATOR, Role.TECHNICIAN, Role.ADMIN);   // ven
private static final Set<Role> CONTRIBUTORS = EnumSet.of(Role.OPERATOR, Role.TECHNICIAN);        // aportan

/** Una incidencia que el usuario actual puede ver: la suya o, si es personal, cualquiera (spec 008). Para un
 *  ciudadano sigue siendo solo la suya: 404 igual que si no existiera y log de acceso denegado (spec 004). */
@Transactional(readOnly = true)
public IncidentResponse findForCurrentUser(Long id) { return toResponse(checkAccess(id, STAFF)); }   // firma igual

/** Para aportar (adjuntos y comentarios): la suya, o cualquiera si es OPERATOR o TECHNICIAN. ADMIN en una ajena:
 *  403. Solo la usan AttachmentService y CommentService (mismo paquete): no amplía la fachada pública. */
IncidentResponse findForContribution(Long id) { return toResponse(checkAccess(id, CONTRIBUTORS)); }

// Única regla de acceso (spec 008, decisión 3)
private Incident checkAccess(Long id, Set<Role> staffAllowed) {
    Long userId = currentUserService.currentUserId();          // sin sesión: 401 antes de mirar nada
    Incident incident = incidentRepository.findById(id).orElseThrow(() -> new IncidentNotFoundException(id));
    if (incident.getReporterId().equals(userId)) {
        return incident;                                        // el dueño, sea cual sea su rol (criterio 15)
    }
    Set<Role> roles = currentUserService.currentUserRoles();
    if (Collections.disjoint(roles, STAFF)) {                   // ciudadano: no revela que existe (decisión 2)
        log.warn("Acceso denegado a la incidencia {} para el usuario {}", id, userId);
        throw new IncidentNotFoundException(id);
    }
    if (Collections.disjoint(roles, staffAllowed)) {            // personal que solo puede ver (ADMIN al aportar)
        throw new ForbiddenException();
    }
    return incident;
}
```

**Quién usa cada método:**
- **Detalle** (`IncidentController`) y los dos **listados**: `findForCurrentUser`.
- **`AttachmentService.upload` y `CommentService.add`:** `findForContribution`. Las reglas de estado (409) no cambian.
- **`AttachmentService.loadContent`:**
  - Primero `currentUserService.currentUserId()`, para que sin sesión dé 401 antes de revelar si el adjunto existe.
  - Después busca el adjunto (404 `ATTACHMENT_NOT_FOUND` si no existe) y llama a `incidentService.findForCurrentUser(attachment.getIncidentId())`.
  - Si esa llamada lanza `IncidentNotFoundException`, la traduce a `AttachmentNotFoundException`, igual que si el adjunto no existiera (criterio 9).
  - **Ya no lee `IncidentRepository`**, que sale del constructor.
  - El log de acceso denegado lo escribe la regla, con el id de la incidencia.

**Logs:** solo se escriben cuando se deniega a un ciudadano, nunca cuando entra el personal. El 403 del `ADMIN` no escribe log, igual que `requireAnyRole` de `identity`.

**Contrato:**
- `@ApiResponse(responseCode = "201", description = "Created")` en `IncidentController.create`, `AttachmentController.upload` y `CommentController.add`. La descripción sigue a la de springdoc ("OK" → "Created").
- Después se regenera `openapi.json`.

**Renombrado:** `IncidentController.findById` pasa a `getIncident`, porque devuelve la incidencia que el usuario puede ver, no cualquiera por id. springdoc toma el `operationId` del nombre del método, así que la instantánea cambia `"operationId": "findById"` por `"getIncident"`. Es la única diferencia en `openapi.json` además de los `201`, y lo decidiste tú (ver "Preguntas abiertas").

## Pasos

Uno cada vez y en orden; cada paso deja el proyecto compilando y en verde. En Windows, `mvnw.cmd`.

| Paso | Quién | Modelo |
|---|---|---|
| 0 (línea base, guardar el plan) | yo | — |
| 1–6 (código y sus tests) | subagente general, uno por paso | `sonnet` |
| 7 (deuda y `CHANGELOG.md`) | subagente general | `sonnet` |
| Comprobar cada paso (diff y test del paso) | yo | — |

A cada subagente: el paso exacto, los principios, que no amplíe el alcance, y que devuelva el diff resumido y la salida del test. Si un paso falla, como mucho 2 intentos y después pregunto.

### 0. Preparación (yo)
- `./mvnw -B verify` como línea base: debería dar 969 tests, todos en verde.
- Guardo el plan en `docs/specs/incidents/008-acceso-personal/plan.md`.
- [x] Hecho

### 1. Regla de acceso en `IncidentService` (primero el test)
- **Tests primero, en `IncidentServiceTest`** (Mockito, con `currentUserRoles()` configurado donde haga falta):
  - `findForCurrentUser_staffOnOthersIncident_returnsItWithoutLoggingDenial`, parametrizado con `OPERATOR`, `TECHNICIAN` y `ADMIN`. Usa `CapturedOutput` y comprueba que no aparece "Acceso denegado" (criterio 1 en unidad).
  - `findForCurrentUser_citizenOnOthersIncident_throwsNotFoundAndLogsDenial`, con `Set.of(CITIZEN)` explícito (criterios 2 y 16). El test actual, con el conjunto vacío, se queda tal cual.
  - `findForCurrentUser_staffWithUnknownId_throwsNotFound` (criterio 3).
  - `findForContribution_ownerWithAnyRole_returnsIt`: un `ADMIN` que es el dueño entra (criterio 15).
  - `findForContribution_operatorOrTechnicianOnOthersIncident_returnsIt`.
  - `findForContribution_adminOnOthersIncident_throwsForbidden`: `ForbiddenException` con `code` `FORBIDDEN` y sin log (criterios 6 y 11 en unidad).
  - `findForContribution_citizenOnOthersIncident_throwsNotFound`: 404 antes que 403 (criterio 14).
- **Fichero:** `IncidentService.java` con `STAFF`, `CONTRIBUTORS`, `checkAccess`, `findForContribution` (de paquete) y el Javadoc de `findForCurrentUser`, que no cambia de firma.
- **Verificar:** `./mvnw -Dtest='IncidentServiceTest,StatusChangeIntegrationTest,StatusChangeServiceTest' test`. Que P3 siga en verde demuestra el criterio 16.
- [x] Hecho

### 2. Detalle: `GET /api/v1/incidents/{id}` (tests de integración)
- **Tests, en `IncidentListIntegrationTest`** (añade `@ExtendWith(OutputCaptureExtension.class)` y configura los roles con `when(currentUserService.currentUserRoles()).thenReturn(Set.of(role))`):
  - `getIncident_asStaffOnOthersIncident_returns200WithoutDenialLog`, parametrizado con los 3 roles (criterio 1).
  - `getIncident_asCitizenOnOthersIncident_returns404AndLogsDenial` (criterio 2).
  - `getIncident_asStaffWithUnknownId_returns404` (criterio 3).
  - `getIncident_withoutSession_returns401`: `currentUserId()` lanza `UnauthenticatedException` (criterio 4).
- **Ficheros:** no cambia código de producción. El controlador ya llama a `findForCurrentUser`, y el renombrado es el paso 6.
- **Verificar:** `./mvnw -Dtest=IncidentListIntegrationTest test`
- [x] Hecho

### 3. Adjuntos (primero el test)
- **Tests:**
  - **`AttachmentServiceTest`:**
    - El constructor pierde `IncidentRepository`.
    - `upload_*` simula `findForContribution` en lugar de `findForCurrentUser`.
    - Nuevo `upload_whenContributionForbidden_propagates403AndStoresNothing`.
    - Los `loadContent_*` simulan `incidentService.findForCurrentUser(42L)`: lo propio da 200; lo ajeno, cuando la regla lanza 404, da `ATTACHMENT_NOT_FOUND` sin tocar el almacenamiento; lo inexistente da `ATTACHMENT_NOT_FOUND` sin llamar a la regla.
  - **`AttachmentIntegrationTest`:**
    - Criterio 5: `OPERATOR` y `TECHNICIAN` suben a una incidencia ajena. 201 y `uploaderId` del personal.
    - Criterio 6: `ADMIN` sube a una ajena. 403 `FORBIDDEN`, sin fila ni fichero.
    - Criterio 7: el personal, `ADMIN` incluido, lista y descarga. 200.
    - Criterio 8: el personal sube en `REJECTED` o `CLOSED`. 409 `INCIDENT_NOT_ACCEPTING_ATTACHMENTS`.
    - Criterio 9: un `CITIZEN` descarga uno ajeno. 404 `ATTACHMENT_NOT_FOUND`, igual que uno inexistente.
    - Criterio 4: subir, listar y descargar sin sesión dan 401, también con un adjunto inexistente.
- **Ficheros:** `AttachmentService.java`. `upload` usa `findForContribution`; `loadContent` pasa por la regla y deja de usar `IncidentRepository`. Se ajusta el Javadoc de la clase, que decía "solo el dueño".
- **Verificar:** `./mvnw -Dtest='AttachmentServiceTest,AttachmentIntegrationTest,AttachmentUploadLimitIntegrationTest' test`
- [x] Hecho

### 4. Comentarios (primero el test)
- **Tests:**
  - **`CommentServiceTest`:** `add_*` simula `findForContribution`. Nuevo `add_whenContributionForbidden_propagates403AndPublishesNothing`. El test de `CommentAdded` comprueba que el `authorId` es el usuario actual, aunque no sea el dueño (criterio 10).
  - **`CommentIntegrationTest`** (añade `@RecordApplicationEvents`):
    - Criterio 10: `OPERATOR` y `TECHNICIAN` comentan en una ajena. 201, `authorId` del personal y `CommentAdded` con ese `authorId`.
    - Criterio 11: `ADMIN` comenta. 403 y nada guardado.
    - Criterio 12: el personal, `ADMIN` incluido, lista y recibe los comentarios del dueño y del personal.
    - Criterio 13: comentar en `REJECTED` o `CLOSED` da 409 `INCIDENT_NOT_ACCEPTING_COMMENTS`.
    - Criterio 14: un `CITIZEN` comenta o lista en una ajena y recibe 404. Ya cubierto; se le añade el rol `CITIZEN` explícito.
    - Criterio 4: comentar y listar sin sesión dan 401.
- **Ficheros:** `CommentService.java`. `add` usa `findForContribution`; se ajusta el Javadoc ("solo el dueño" y D-18). `CommentAdded` no cambia.
- **Verificar:** `./mvnw -Dtest='CommentServiceTest,CommentIntegrationTest' test`
- [x] Hecho

### 5. `201` en el contrato
- **Ficheros:** `IncidentController.java`, `AttachmentController.java` y `CommentController.java` (un `@ApiResponse` por método), y `docs/api/openapi.json` regenerado.
- **Test:** `OpenApiContractTest`, con la instantánea regenerada. Compruebo con `git diff docs/api/openapi.json` que solo cambian tres bloques: `"200"/"OK"` → `"201"/"Created"`, con el mismo `$ref`.
- **Verificar:** `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`, y después `./mvnw -Dtest='OpenApiContractTest,OpenApiDescriptionIntegrationTest,IncidentControllerTest,AttachmentControllerTest,CommentControllerTest' test`. Los tests web ya comprueban que el runtime sigue dando 201.
- [x] Hecho

### 6. Renombrar el método del detalle
- **Ficheros:**
  - `IncidentController.java`: `findById` pasa a `getIncident`, con un Javadoc de una línea.
  - `IncidentControllerTest`: los nombres de sus dos tests (`findById_*` → `getIncident_*`).
  - `openapi.json` regenerado, con el `operationId` nuevo.
- **Verificar:** `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y `./mvnw -Dtest='OpenApiContractTest,IncidentControllerTest' test`.
- [x] Hecho

### 7. Deuda y CHANGELOG
- **`deuda-tecnica.md`** (CRLF):
  - D-10, D-11 y D-18 pasan a "Cerrada (spec incidents/008)", con #112.
  - D-17: el "Revisar cuando" pasa a "que otros ciudadanos puedan ver los adjuntos" y se quita #42 de "Se resuelve con".
  - D-22 nueva, con el texto de la spec.
- **`CHANGELOG.md`, en `[Unreleased]` → `### Added`:** el acceso del personal (quién ve y quién aporta; 404 para el ciudadano y 403 para el `ADMIN`) y la descarga con `Authorization` + `URL.createObjectURL`.
- **`CHANGELOG.md`, en `### Changed`:** los `201` en el contrato y el `operationId` `getIncident`.
- [x] Hecho

### Fase C
1. `./mvnw -B verify` completo, con `ModularityTests` y `OpenApiContractTest`. Reviso el `git diff` de `openapi.json`.
2. **Prueba manual con `curl`** (`./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`):
   - login de los cuatro usuarios de ejemplo;
   - el ciudadano crea una incidencia y sube un JPEG;
   - el operador ve el detalle, lista y descarga el adjunto, y comenta (201);
   - el `ADMIN` ve el detalle (200) y comenta (403);
   - un ciudadano registrado con `POST /auth/register` pide el detalle (404).

   Al terminar, paro la JVM por su PID.
3. `spec-verifier` (`opus`) con la lista de comprobaciones de la tarea.
4. Corrijo y vuelvo a ejecutar `verify`. Marco los pasos, la spec pasa a `implementada` y preparo el informe.

## Criterio → test

| # | Test(s) |
|---|---|
| 1 | `IncidentListIntegrationTest.getIncident_asStaffOnOthersIncident_*` (3 roles, sin log), `IncidentServiceTest.findForCurrentUser_staffOnOthersIncident_*` |
| 2 | `IncidentListIntegrationTest.getIncident_asCitizenOnOthersIncident_*` (log), `IncidentServiceTest.findForCurrentUser_citizenOnOthersIncident_*` |
| 3 | `IncidentListIntegrationTest.getIncident_asStaffWithUnknownId_returns404`, `IncidentServiceTest.findForCurrentUser_staffWithUnknownId_*` |
| 4 | Tests `*_withoutSession_returns401` en `IncidentListIntegrationTest`, `AttachmentIntegrationTest` y `CommentIntegrationTest` (los 6 endpoints) |
| 5–9 | `AttachmentIntegrationTest` (personal sube, `ADMIN` 403, lista y descarga, 409, `CITIZEN` 404), `AttachmentServiceTest` |
| 10–14 | `CommentIntegrationTest` (incluye `CommentAdded` con `@RecordApplicationEvents`), `CommentServiceTest` |
| 15 | `IncidentServiceTest.findForContribution_ownerWithAnyRole_*` y todos los tests del dueño que ya existen (004–006), sin cambios y en verde |
| 16 | `StatusChangeIntegrationTest` (P3, real; `CITIZEN` ajeno da 404 en `reopen` e historial) y `IncidentServiceTest.findForCurrentUser_citizenOnOthersIncident_*` |
| 17 | `OpenApiContractTest` con la instantánea regenerada (3 × `201`) |
| 18 | `ModularityTests` |

## ¿Qué haría fallar esto?

- **La regla concede por "no es `CITIZEN`" en vez de "es personal":** con el conjunto vacío de los mocks todos entrarían. Lo detectan los tests actuales de 404, que no configuran roles.
- **El `ADMIN` puede aportar:** criterios 6 y 11.
- **Un ciudadano recibe 403 en lugar de 404** (revelaría que existe): criterio 14 y `findForContribution_citizenOnOthersIncident_throwsNotFound`.
- **Se escribe log cuando entra el personal:** criterio 1, con `CapturedOutput`.
- **La descarga ajena da `INCIDENT_NOT_FOUND`, o revela que existe:** criterio 9.
- **Sin sesión, un adjunto inexistente da 404 en vez de 401:** criterio 4, con un id inexistente.
- **P3 cambia:** `StatusChangeIntegrationTest` (real).
- **`@ApiResponse` añade el 201 pero deja también el 200, o pierde el esquema:** el diff de `openapi.json` en el paso 5, y `OpenApiContractTest` en modo `STRICT`.
- **Un método de paquete sobre el proxy de CGLIB no se intercepta:** Spring 6 y posteriores interceptan los métodos de paquete en los proxies de clase. Lo prueban los tests de integración de los pasos 3 y 4, que pasan por el bean real.

## Decisiones menores (irán al informe)

1. **`findForContribution` es de paquete,** no pública. Solo la usan `AttachmentService` y `CommentService` (mismo paquete), así que la fachada pública no cambia.
2. **El 403 del `ADMIN` no escribe log,** igual que `requireAnyRole`. El log de acceso denegado es el del ciudadano (spec 004).
3. **El log de una descarga denegada pasa a ser el de la incidencia.** Antes decía "al adjunto"; ahora lo escribe la única regla.
4. **`loadContent` llama primero a `currentUserId()`** para dar 401 antes de revelar si el adjunto existe.
5. **`@ApiResponse(201)` y no `@ResponseStatus`,** porque no toca el runtime y el proyecto no usa `@ResponseStatus`.
6. **Las specs 004–006 no se tocan;** la 008 ya dice qué queda superado.

## Revisión (`spec-verifier`)

Veredicto inicial NO LISTO por un único punto, corregido junto con el resto:
- **I-1:** el test del criterio 15 no usaba el rol. Ahora el dueño entra con cada rol y se comprueba que la regla ni siquiera lee sus roles.
- **I-2:** la descarga ajena vuelve a tener test del log de acceso denegado. Ahora lo escribe la regla común, con el id de la incidencia.
- **M-1:** el texto de D-17.
- **M-2:** `$.code` `FORBIDDEN` en el 403 de adjuntos.
- **M-4:** líneas de más de 120 caracteres.
- **M-5:** el nombre del test del id inexistente.
- **M-6:** las referencias a líneas del plan y de la spec.
- **M-3 se queda:** el import de `ForbiddenException` lo usa el `@throws` del Javadoc.

## Preguntas abiertas

Ninguna. Decidido contigo: el método pasa a `getIncident` y el `operationId` cambia de `findById` a `getIncident`. Es la única diferencia en `openapi.json` además de los tres `201`, y se explicará en el informe y en el PR.
