# Plan · 009 · Número de avisos sin leer

Spec: [spec.md](spec.md)

## Pasos

### 1. Consulta del recuento

- Ficheros: `lifecycle/domain/NotificationRepository.java` (`countByRecipientIdAndReadFalse`).
- Test que lo demuestra: `NotificationRepositoryIntegrationTest` (Testcontainers): cuenta solo los no leídos del destinatario, 0 sin avisos y no cuenta los de otro usuario.
- Verificar: `./mvnw -Dtest=NotificationRepositoryIntegrationTest test`
- [x] Hecho

### 2. Servicio

- Ficheros: `lifecycle/UnreadNotificationCountResponse.java` (record), `lifecycle/NotificationService.java` (`countMyUnread()`, con el usuario de `CurrentUserService`, solo lectura).
- Test que lo demuestra: `NotificationServiceTest`: devuelve el recuento del usuario actual; sin sesión propaga el 401 de `CurrentUserService`.
- Verificar: `./mvnw -Dtest=NotificationServiceTest test`
- [x] Hecho

### 3. Endpoint

- Ficheros: `lifecycle/web/NotificationController.java` (`GET /unread-count`, con sus `@ApiResponse` de 200 y 401 como el resto).
- Test que lo demuestra: `NotificationControllerTest` (200 con `{ "unreadCount": 3 }`) y `NotificationControllerAuthenticationTest` (401 en ProblemDetail sin token y con un token no válido).
- Verificar: `./mvnw -Dtest='NotificationController*Test' test`
- [x] Hecho

### 4. Flujo completo

- Ficheros: `NotificationIntegrationTest`.
- Test que lo demuestra: dos usuarios con avisos; cada uno ve su número; tras `:read` baja en uno y, al marcar el mismo otra vez, no cambia.
- Verificar: `./mvnw -Dtest=NotificationIntegrationTest test`
- [x] Hecho

### 5. Contrato y documentación

- Ficheros: `docs/api/openapi.json` (regenerado), `CHANGELOG.md` (Added), spec a `estado: implementada` al terminar.
- Test que lo demuestra: `OpenApiContractTest`.
- Verificar: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test` y después `./mvnw -Dtest=OpenApiContractTest test`
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde (pega aquí el resumen de la salida)

  ```
  [INFO] Tests run: 1448, Failures: 0, Errors: 0, Skipped: 0
  [INFO] BUILD SUCCESS
  [INFO] Total time:  03:14 min
  ```
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `NotificationRepositoryIntegrationTest` y `NotificationControllerTest`
  - Criterio 2 → `NotificationRepositoryIntegrationTest`
  - Criterio 3 → `NotificationIntegrationTest`
  - Criterio 4 → `NotificationIntegrationTest`
  - Criterio 5 → `NotificationControllerAuthenticationTest`
  - Criterio 6 → `OpenApiContractTest`
- [x] `docs/api/openapi.json` regenerado
- [x] Sin cambios en `workspace.dsl` ni ADR: no cambia la estructura

## ¿Qué haría fallar esto?

- Contar los avisos de otro usuario → lo detecta el test de dos usuarios del paso 4.
- Que la ruta `unread-count` choque con `/{id}:read` → lo detecta el test web del paso 3.
- Olvidar regenerar el contrato → falla `OpenApiContractTest` en el CI.

## Riesgos y notas

- Sin migración ni índice nuevo (spec, decisión 2). Si la medición con la carga de datos lo pide, irá en otra spec con esa medición.
- PR con `Refs #209`: el issue lo cierra el PR del frontend (spec `frontend/010`).
