# Plan · 020 · Servicio de auditoría mínimo

Spec: [spec.md](spec.md)

Todo el código va en `services/audit/`, salvo `docker-compose.yml` y `.github/workflows/ci.yml`. Los comandos de los pasos 1 a 7 se ejecutan dentro de `services/audit/`.

Decisiones del plan:

- Persistencia con `JdbcClient` y SQL, sin JPA. La inserción idempotente es un `insert ... on conflict (event_id) do nothing`, y un registro de solo añadir no necesita entidades.
- Paquete raíz `com.urbanpulse.audit`, con un solo módulo. El servicio es pequeño y no necesita Spring Modulith.

## Pasos

### 1. Esqueleto del proyecto

- Ficheros: `services/audit/pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/wrapper/`, `src/main/java/com/urbanpulse/audit/AuditApplication.java`, `src/main/resources/application.yml` y `src/test/java/.../TestcontainersConfiguration.java` (`postgres:16`).
  - El padre `spring-boot-starter-parent` tiene la misma versión que el `pom.xml` del monolito en `develop` al escribir el código.
  - Dependencias: web, validation, jdbc, flyway, postgresql, actuator, springdoc y Testcontainers.
  - `application.yml`: las variables y los puertos de la [spec](spec.md#configuración).
- Test que lo demuestra: `AuditApplicationTests` (el contexto arranca contra PostgreSQL de Testcontainers).
- Verificar: `./mvnw -q -Dtest=AuditApplicationTests test`
- [x] Hecho

### 2. Esquema: registro y textos libres

- Ficheros: `src/main/resources/db/migration/V202612180900__audit_events.sql`, con las dos tablas de la [spec](spec.md#datos-adr-0005), `unique (event_id)`, el `CHECK` de los estados y el disparador.
- Test que lo demuestra: `AuditSchemaIntegrationTest`.
  - `UPDATE` y `DELETE` en `audit_events` fallan (criterio 10).
  - `DELETE` en `audit_event_texts` se permite y el evento no cambia (criterio 12).
  - Un estado sin el otro lo rechaza el `CHECK`.
- Verificar: `./mvnw -q -Dtest=AuditSchemaIntegrationTest test`
- [x] Hecho

### 3. Errores y `X-Request-ID`

- Ficheros: `web/ProblemDetailHandler.java` y `web/RequestIdFilter.java`, copiados del monolito con solo lo que usa el servicio: 400 `MALFORMED_REQUEST`, 422 `VALIDATION_ERROR` con `errors[]` y 500 `INTERNAL_ERROR` sin detalles.
- Test que lo demuestra: `ProblemDetailWebTest`.
  - JSON roto: 400 `MALFORMED_REQUEST` (criterio 7).
  - Cada respuesta lleva `X-Request-ID`, el recibido o uno nuevo (criterio 9).
- Verificar: `./mvnw -q -Dtest=ProblemDetailWebTest test`
- [x] Hecho

### 4. Clave de servicio

- Ficheros: `web/ServiceKeyFilter.java` y `ServiceKeyProperties.java`.
  - El filtro solo actúa en `/internal/**`, compara con `MessageDigest.isEqual` y responde 401 `INVALID_SERVICE_KEY`.
  - `AUDIT_SERVICE_KEY` es obligatoria: sin ella, el servicio no arranca.
- Test que lo demuestra: `ServiceKeyFilterWebTest`.
  - Sin cabecera o con otra clave: 401, sin llegar al controlador (criterio 6).
  - Con la clave correcta, pasa. `/actuator/health` no pide clave.
- Verificar: `./mvnw -q -Dtest=ServiceKeyFilterWebTest test`
- [x] Hecho

### 5. Ruta interna y validación del sobre

- Ficheros: `AuditEventEnvelope.java` (el record de la spec, con la regla "los dos estados o ninguno"), `AuditEventController.java` y `AuditEventIngestion.java` (interfaz, simulada en este paso).
- Test que lo demuestra: `AuditEventControllerWebTest`.
  - Sobre nuevo: 201; repetido: 200.
  - Cada caso del criterio 8: 422 `VALIDATION_ERROR`, sin llamar al servicio.
  - Se aceptan `actor` y `data` nulos.
- Verificar: `./mvnw -q -Dtest=AuditEventControllerWebTest test`
- [x] Hecho

### 6. Guardar sin duplicar

- Ficheros: `JdbcAuditEventIngestion.java`. En una sola transacción:
  - inserta el evento con `on conflict do nothing`;
  - si es nuevo y trae `detail`, genera una sal de 16 bytes con `SecureRandom`, guarda texto y sal en `audit_event_texts` y la huella en el evento;
  - guarda en `payload` el `data` sin `detail`.
- Test que lo demuestra: `AuditEventIngestionIntegrationTest`, con la ruta real y Testcontainers.
  - Nuevo: 201 con todas las columnas (criterio 1). Repetido: 200 y una fila con los datos del primero (criterio 2).
  - Dos envíos simultáneos del mismo `eventId`: un 201, un 200 y una fila (criterio 3).
  - Actor nulo (criterio 4). Sin `incidentUuid`, con el recurso de `data` (criterio 5).
  - Con `detail`: texto y sal en su tabla, huella correcta y `payload` sin el texto (criterio 11). Sin `detail`: sin fila de texto ni huella (criterio 13).
- Verificar: `./mvnw -q -Dtest=AuditEventIngestionIntegrationTest test`
- [x] Hecho

### 7. Contrato OpenAPI

- Ficheros: `services/audit/docs/openapi.json` y `OpenApiContractTest.java`, que funciona como el del monolito: compara `/v3/api-docs` con la instantánea y la regenera con `-DupdateSnapshot=true`.
- Test que lo demuestra: `OpenApiContractTest` (criterio 15).
- Verificar: `./mvnw -q -Dtest=OpenApiContractTest test`
- [x] Hecho

### 8. Docker y Docker Compose

- Ficheros:
  - `services/audit/Dockerfile`, con el mismo patrón que el del monolito.
  - `docker-compose.yml`: `audit-db` (`postgres:16`, volumen propio y healthcheck `pg_isready`) y `audit-service` (perfil `app`, `depends_on` con `condition: service_healthy`, healthcheck en `:8081/actuator/health` y puerto `127.0.0.1:8082:8080`).
  - `.env.example`, con las variables de la spec y valores de ejemplo.
  - `services/audit/README.md`: cómo arrancarlo y probar la ruta con `curl`.
- Test que lo demuestra: criterio 14, a mano. `audit-service` queda `healthy`, y el mismo sobre enviado dos veces con `curl` da 201 y después 200.
- Verificar: `docker compose --profile app up -d --build audit-service && docker compose ps audit-db audit-service`
- [ ] Hecho

### 9. Job de CI

- Ficheros: `.github/workflows/ci.yml`, con un job `audit-service`.
  - En una PR que no cambia `services/audit/` ni `ci.yml`, termina sin hacer nada, con el mismo filtro que `performance-smoke`.
  - Si no, Java 17 y `./mvnw -B verify` en `services/audit/`.
- Test que lo demuestra: criterio 16. El job corre en esta PR y se salta en una que no toca el servicio.
- Verificar: el run del CI de la PR.
- [ ] Hecho

## Verificación final

- [ ] `./mvnw -B verify` en verde en `services/audit/`, y la suite del monolito en verde en el CI.
- [ ] Cada criterio de la spec tiene su test o su comprobación en los pasos 8 y 9.
- [ ] `services/audit/docs/openapi.json` al día.
- [ ] `workspace.dsl`: el contenedor de auditoría sigue con el tag `Futuro` hasta que el monolito le envíe eventos. Se revisa en la spec del paso 3.

## ¿Qué haría fallar esto?

- Riesgo 1: dos envíos simultáneos insertan dos filas → lo impide `unique (event_id)`; se detecta con la prueba de concurrencia del paso 6.
- Riesgo 2: alguien modifica el registro desde SQL → lo rechaza el disparador; se detecta con `AuditSchemaIntegrationTest`.
- Riesgo 3: el texto libre se queda en `payload` y no se puede borrar → el paso 6 comprueba que `payload` no lleva `detail`.
- Riesgo 4: la clave no coincide entre el monolito y el servicio → el canal recibe 401 y deja el evento pendiente, con aviso por métrica. Los dos leen `AUDIT_SERVICE_KEY`.
- Riesgo 5: un 4xx inesperado manda el evento a `failed_events` del monolito → cada código de la spec tiene su prueba web.

## Riesgos y notas

- El job `build` del monolito no cambia: `services/audit/` tiene su propio `pom.xml` y no es un módulo del raíz.
