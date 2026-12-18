# Plan · 020 · Servicio de auditoría mínimo

Spec: [spec.md](spec.md)

Todo el código va en `services/audit/`, salvo `docker-compose.yml` y `.github/workflows/ci.yml`. Los comandos de los pasos 1 a 7 se ejecutan dentro de `services/audit/`.

Decisiones del plan:

- Persistencia con `JdbcClient` y SQL, sin JPA. La inserción idempotente es un `insert ... on conflict (event_id) do nothing`, y en un registro de solo añadir no hace falta una entidad.
- Paquete raíz `com.urbanpulse.audit`, con un solo módulo: el servicio es pequeño y no necesita Spring Modulith.

## Pasos

### 1. Esqueleto del proyecto

- Ficheros: `services/audit/pom.xml` (padre `spring-boot-starter-parent` 4.0.5 como el monolito; web, validation, jdbc, flyway, postgresql, actuator, springdoc y Testcontainers), `mvnw`, `mvnw.cmd`, `.mvn/wrapper/`, `src/main/java/com/urbanpulse/audit/AuditApplication.java`, `src/main/resources/application.yml` (variables de la spec, puerto 8080 y gestión en 8081), `src/test/java/.../TestcontainersConfiguration.java` (`postgres:16`).
- Test que lo demuestra: `AuditApplicationTests` (el contexto arranca contra PostgreSQL de Testcontainers).
- Verificar: `./mvnw -q -Dtest=AuditApplicationTests test`
- [ ] Hecho

### 2. Esquema: registro y textos libres

- Ficheros: `src/main/resources/db/migration/V202612180900__audit_events.sql` (las dos tablas, `unique (event_id)`, `CHECK` de los estados y el disparador que rechaza `UPDATE` y `DELETE` en `audit_events`).
- Test que lo demuestra: `AuditSchemaIntegrationTest`: `UPDATE` y `DELETE` en `audit_events` fallan (criterio 10); `DELETE` en `audit_event_texts` se permite y deja el evento igual (criterio 12); un estado sin el otro lo rechaza el `CHECK`.
- Verificar: `./mvnw -q -Dtest=AuditSchemaIntegrationTest test`
- [ ] Hecho

### 3. Errores y `X-Request-ID`

- Ficheros: `web/ProblemDetailHandler.java` (400 `MALFORMED_REQUEST`, error de validación con `errors[]`, 500 `INTERNAL_ERROR` sin detalles) y `web/RequestIdFilter.java`, copiados del monolito y recortados a lo que usa el servicio (ADR-0022).
- Test que lo demuestra: `ProblemDetailWebTest`: JSON roto da 400 `MALFORMED_REQUEST` (criterio 7); cada respuesta lleva `X-Request-ID`, el recibido o uno nuevo (criterio 9).
- Verificar: `./mvnw -q -Dtest=ProblemDetailWebTest test`
- [ ] Hecho

### 4. Clave de servicio

- Ficheros: `web/ServiceKeyFilter.java` (solo en `/internal/**`; compara con `MessageDigest.isEqual`; 401 `INVALID_SERVICE_KEY` en ProblemDetail), `ServiceKeyProperties.java` (`AUDIT_SERVICE_KEY` obligatoria: sin ella el servicio no arranca).
- Test que lo demuestra: `ServiceKeyFilterWebTest`: sin cabecera o con otra clave, 401 y no llega al controlador (criterio 6); con la clave correcta, pasa. `/actuator/health` no pide clave.
- Verificar: `./mvnw -q -Dtest=ServiceKeyFilterWebTest test`
- [ ] Hecho

### 5. Ruta interna y validación del sobre

- Ficheros: `AuditEventEnvelope.java` (record de la spec, con Bean Validation y la regla "los dos estados o ninguno"), `AuditEventController.java` (`POST /internal/v1/audit-events`; 201 o 200 según lo que devuelva el servicio), `AuditEventIngestion.java` (interfaz, simulada en este paso).
- Test que lo demuestra: `AuditEventControllerWebTest`: sobre válido nuevo da 201 y repetido da 200; cada caso no válido del criterio 8 da error de validación y no llama al servicio; `actor` nulo y `data` nulo se aceptan.
- Verificar: `./mvnw -q -Dtest=AuditEventControllerWebTest test`
- [ ] Hecho

### 6. Guardar sin duplicar

- Ficheros: `JdbcAuditEventIngestion.java` (en una transacción: inserta el evento con `on conflict do nothing`; si es nuevo y trae `detail`, genera 16 bytes de sal con `SecureRandom`, guarda texto y sal en `audit_event_texts` y la huella SHA-256 en el evento; `payload` = `data` sin `detail`).
- Test que lo demuestra: `AuditEventIngestionIntegrationTest`, con la ruta real y Testcontainers:
  - nuevo, 201 con todas las columnas (criterio 1); repetido, 200 y una fila con los datos del primero (criterio 2);
  - dos envíos simultáneos con el mismo `eventId`: un 201, un 200 y una fila (criterio 3);
  - actor nulo (criterio 4); sin `incidentUuid`, con recurso de `data` (criterio 5);
  - con `detail`: texto y sal en su tabla, huella correcta y `payload` sin el texto (criterio 11); sin `detail`, sin fila de texto ni huella (criterio 13).
- Verificar: `./mvnw -q -Dtest=AuditEventIngestionIntegrationTest test`
- [ ] Hecho

### 7. Contrato OpenAPI

- Ficheros: `services/audit/docs/openapi.json` (instantánea), `OpenApiContractTest.java` (compara `/v3/api-docs` con la instantánea y la regenera con `-DupdateSnapshot=true`, como en el monolito).
- Test que lo demuestra: `OpenApiContractTest` (criterio 15).
- Verificar: `./mvnw -q -Dtest=OpenApiContractTest test`
- [ ] Hecho

### 8. Docker y Docker Compose

- Ficheros: `services/audit/Dockerfile` (mismo patrón que el del monolito), `docker-compose.yml` (`audit-db`: `postgres:16` con volumen propio y healthcheck `pg_isready`; `audit-service`: perfil `app`, `depends_on` con `condition: service_healthy`, healthcheck en `:8081/actuator/health`, `127.0.0.1:8082:8080`), `.env.example` (las variables de la spec, con valores de ejemplo), `services/audit/README.md` (cómo arrancarlo y probar la ruta con `curl`).
- Test que lo demuestra: criterio 14, a mano: `audit-service` en `healthy` y un mismo sobre enviado dos veces con `curl` da 201 y después 200.
- Verificar: `docker compose --profile app up -d --build audit-service && docker compose ps audit-db audit-service`
- [ ] Hecho

### 9. Job de CI

- Ficheros: `.github/workflows/ci.yml` (job `audit-service`: si es una PR y no cambia `^services/audit/` ni `ci.yml`, termina sin hacer nada, con el mismo patrón que `performance-smoke`; si no, Java 17 y `./mvnw -B verify` en `services/audit/`).
- Test que lo demuestra: criterio 16: el job se ejecuta en esta PR y se salta en una PR que no toca el servicio.
- Verificar: el run del CI de la PR.
- [ ] Hecho

## Verificación final

- [ ] `./mvnw -B verify` en verde en `services/audit/`, y la suite del monolito en verde en el CI (no cambia `src/`).
- [ ] Cada criterio de la spec tiene su test o su comprobación del paso 8 o del 9.
- [ ] `services/audit/docs/openapi.json` al día.
- [ ] `workspace.dsl`: el contenedor de auditoría sigue con el tag `Futuro` hasta que el monolito le envíe eventos (paso 3 del DD). Se revisa en esa spec.

## ¿Qué haría fallar esto?

- Riesgo 1: dos envíos simultáneos insertan dos filas → lo impide `unique (event_id)` y se detecta con la prueba de concurrencia del paso 6.
- Riesgo 2: alguien modifica el registro desde SQL → el disparador lo rechaza; se detecta con `AuditSchemaIntegrationTest`.
- Riesgo 3: el texto libre queda en `payload` y no se puede borrar → se detecta en el paso 6, que comprueba que `payload` no lleva `detail`.
- Riesgo 4: la clave de servicio no coincide entre el monolito y el servicio → el canal recibe 401 y deja el evento pendiente con una métrica de aviso. Los dos leen `AUDIT_SERVICE_KEY`.
- Riesgo 5: un 4xx inesperado manda el evento a `failed_events` del monolito → los códigos de la spec cubren todos los casos y cada uno tiene su prueba web.

## Riesgos y notas

- Las preguntas abiertas 1 a 3 de la spec cambian el código de los pasos 3, 5 y 6. Hay que cerrarlas antes de empezar el build.
- El job `build` del monolito no cambia: `services/audit/` tiene su propio `pom.xml` y no es un módulo del raíz.
