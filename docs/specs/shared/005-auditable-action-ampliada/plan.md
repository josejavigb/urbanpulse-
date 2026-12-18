# Plan · 005 · `AuditableAction` con la incidencia, los estados y el nombre del actor

Spec: [spec.md](spec.md)

## Pasos

### 1. El evento con los campos nuevos

- Ficheros:
  - `shared/AuditableAction.java`: tres componentes nuevos al final (`incidentUuid`, `fromStatus`, `toStatus`). El constructor compacto valida los estados: los dos o ninguno, en MAYUSCULAS_SNAKE y de 32 caracteres como mucho. `of(...)` los deja vacíos. Nuevos `withIncident(UUID)` (rechaza `null`) y `withStatusChange(String, String)`, que devuelven una copia con el mismo `eventId`. Javadoc al día.
  - `AuditableActionTest`: los casos nuevos. Las dos llamadas que hoy usan el constructor completo pasan a los diez parámetros.
- Test que lo demuestra (criterios 1 a 4):
  - `of` deja los tres campos vacíos;
  - `withIncident` y `withStatusChange` devuelven una copia con el mismo `eventId` y el resto igual;
  - se rechazan un solo estado, un estado en minúsculas, uno de 33 caracteres y `withIncident(null)`.
- Verificar: `./mvnw -Dtest=AuditableActionTest test`
- [x] Hecho

### 2. Guardarlos en la auditoría local

- Ficheros:
  - nueva migración `V202612151200__identity_add_incident_fields_to_audit_logs.sql`: las tres columnas, nulables (`uuid`, `varchar(32)`, `varchar(32)`). Posterior a la última de `develop` (`V202612111215`).
  - `identity/audit/AuditLog.java`: los tres campos con sus `@Column`, y `from(event)` los copia.
  - `identity/audit/AuditLogRepository.insertIfAbsent`: las tres columnas nuevas, con su `cast` para los nulos.
  - `AuditLogListenerIntegrationTest`: los casos nuevos (`AuditLogRepositoryIntegrationTest` no cambia: el `on conflict` del duplicado tampoco).
- Test que lo demuestra (criterios 5 y 6):
  - un evento con los tres campos deja la fila con ellos;
  - uno sin ellos, las columnas vacías;
  - el mismo evento dos veces deja una sola fila.
- Verificar: `./mvnw -Dtest='AuditLogRepositoryIntegrationTest,AuditLogListenerIntegrationTest,DatabaseMigrationTest' test`
- [x] Hecho

### 3. Publicaciones antiguas y API sin cambios

- Ficheros:
  - `AuditLogListenerIntegrationTest` (o una clase nueva `AuditableActionLegacyEventIntegrationTest`, como `IncidentCreatedLegacyEventIntegrationTest`): inserta en `event_publication` una publicación con el JSON de antes, sin los campos nuevos, la vuelve a procesar y comprueba la fila.
- Test que lo demuestra (criterios 7 y 8):
  - la publicación antigua se guarda con los campos nuevos vacíos y queda completada;
  - `OpenApiContractTest` sigue en verde sin regenerar `openapi.json`.
- Verificar: `./mvnw -Dtest='AuditableActionLegacyEventIntegrationTest,OpenApiContractTest,AuditLogQueryIntegrationTest' test`
- [x] Hecho

### 4. El nombre en el directorio de usuarios

- Ficheros:
  - `identity/UserDirectory.java`: `Optional<String> nameOf(Long userId)`, con su Javadoc (sin usuario actual ni rol, como `emailOf`).
  - `identity/auth/DatabaseUserDirectory.java`: la implementación, igual que `emailOf`.
  - `DatabaseUserDirectoryTest` y `DatabaseUserDirectoryIntegrationTest`: los casos nuevos.
- Test que lo demuestra (criterios 9 y 10):
  - con un usuario, su nombre completo; con un id que no existe o `null`, vacío;
  - si el repositorio falla, la excepción sale;
  - se llama sin token y sin petición (desde un test sin contexto de petición).
- Verificar: `./mvnw -Dtest='DatabaseUserDirectoryTest,DatabaseUserDirectoryIntegrationTest' test`
- [x] Hecho

### 5. Documentación

- Ficheros:
  - `AGENTS.md`: en "Registro de auditoría", que `AuditableAction` admite `withIncident` y `withStatusChange` y que cada módulo los rellena en sus eventos de incidencias; en "Directorio de usuarios", `nameOf`.
  - la skill `backend-module` (en `.agents/skills/`, y después `sync-claude`), si explica cómo publicar `AuditableAction`;
  - la spec `identity/008`, una nota que remite a esta;
  - `docs/architecture.md`, si describe las columnas de `audit_logs`;
  - `CHANGELOG.md` (Added) y la spec en `implementada`.
- Test que lo demuestra: el job `build` comprueba que `.claude/` está sincronizado; revisión de enlaces.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --short .claude`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 2538, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`
- [x] Cada criterio de aceptación tiene su test:
  - Criterios 1 a 4 → `AuditableActionTest`
  - Criterios 5 y 6 → `AuditLogListenerIntegrationTest` (el 6, con sus tests de duplicado de siempre)
  - Criterio 7 → `AuditableActionLegacyEventIntegrationTest`
  - Criterio 8 → `OpenApiContractTest`, `AuditLogQueryIntegrationTest`
  - Criterios 9 y 10 → `DatabaseUserDirectoryTest`, `DatabaseUserDirectoryIntegrationTest`
- [x] `docs/api/openapi.json`: no cambia
- [x] `workspace.dsl` y ADR: no cambian

## ¿Qué haría fallar esto?

- Un módulo que construye `AuditableAction` con el constructor completo deja de compilar → hoy solo lo hacen `of` y `AuditableActionTest`; el build lo detecta.
- Jackson no sabe leer un record antiguo sin los campos nuevos → el test del paso 3 lo reproduce con el JSON real de antes.
- La migración choca con otra de la misma fecha en una PR abierta → se comprueba el nombre contra las PR abiertas antes de subir.
- El trigger de solo añadir de `audit_logs` impide la migración → añadir columnas no es un `UPDATE` ni un `DELETE`; el test de migración lo confirma.

## Riesgos y notas

- No se toca ningún evento de otro módulo: cada dueño añade `withIncident` y `withStatusChange` en sus PR (#287 de José; Fernando y Juanjo cuando les toque).
