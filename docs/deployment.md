# Despliegue

## Estado actual

Hoy UrbanPulse **solo se ejecuta en local**: la base de datos PostgreSQL 16 en Docker Compose y el backend Spring Boot en la máquina de cada persona. No hay entorno desplegado.

> **Pendiente de confirmar con el profesor:** el despliegue en un servidor público o en AWS. El stack menciona que AWS "llegará más adelante", pero no es una decisión tomada ni un hecho; no debe asumirse hasta confirmarlo.

## Requisitos

- Java 17
- Docker con Docker Compose (también lo necesitan los tests, que usan Testcontainers)
- Maven no hace falta instalarlo: el repositorio incluye el wrapper (`./mvnw` en Linux/macOS, `mvnw.cmd` en Windows)

## Arranque en local

1. (Opcional) Copia `.env.example` a `.env` para cambiar la configuración. Sin él se usan los valores por defecto de desarrollo.
2. Levanta la base de datos y Mailpit, el servidor de correo de pruebas:

   ```bash
   docker compose up -d
   ```

3. Define `JWT_SECRET`, el secreto con el que se firman los tokens de acceso. **Sin él, el backend no arranca.** Genera uno una vez y guárdalo en tu IDE o en tu terminal, nunca en el repositorio:

   ```bash
   export JWT_SECRET="$(openssl rand -base64 48)"
   ```

   En Windows sirve el mismo comando desde Git Bash. En PowerShell 7: `$env:JWT_SECRET = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(48))` (solo dura la sesión de esa terminal).

4. Arranca el backend con el perfil `dev`, que crea los usuarios de ejemplo:

   ```bash
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
   ```

5. Swagger UI: http://localhost:8080/swagger-ui.html

Para parar la base de datos y Mailpit: `docker compose down` (añade `-v` para borrar también los datos).

### Correo en local (Mailpit)

Las notificaciones también se envían por correo a quien lo activa (ADR-0013, spec `lifecycle/005`). En local, el correo va a **Mailpit**, que levanta `docker compose up -d`. Mailpit no envía nada real: recibe el SMTP y lo muestra.

- SMTP: `localhost:1025`. El perfil `dev` ya apunta ahí (`application-dev.yml`).
- Interfaz web: http://localhost:8025, y su API en http://localhost:8025/api/v1/messages.
- Cada usuario activa el correo con `PUT /api/v1/notification-preferences` y `{"emailEnabled": true}`; está desactivado por defecto.
- Sin `SPRING_MAIL_HOST` (y fuera del perfil `dev`) no se envía nada: la entrega de esas notificaciones queda en `FAILED` y la aplicación arranca igual.
- El SMTP tiene tiempos de espera de 5 s para conectar, leer y escribir (`spring.mail.properties.mail.smtp.connectiontimeout`, `timeout` y `writetimeout` en `application.yml`). Sin ellos, un servidor que no responde dejaría colgado el hilo del listener con su transacción abierta; con ellos, el envío falla y la entrega queda en `FAILED`.

### Usuarios de ejemplo e inicio de sesión (perfil `dev`)

Con el perfil `dev` hay un usuario de cada rol (spec `identity/003`). Todos tienen la contraseña **`urbanpulse-dev`**, que solo existe en desarrollo:

| Correo | Rol |
|---|---|
| `ciudadano@urbanpulse.dev` | `CITIZEN` |
| `operador@urbanpulse.dev` | `OPERATOR` |
| `tecnico@urbanpulse.dev` | `TECHNICIAN` |
| `admin@urbanpulse.dev` | `ADMIN` |

Los endpoints que usan el usuario actual (por ejemplo, todos los de incidencias) piden el token en la cabecera `Authorization`. Sin token responden `401`:

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"ciudadano@urbanpulse.dev","password":"urbanpulse-dev"}' | jq -r .accessToken)
curl localhost:8080/api/v1/users/me -H "Authorization: Bearer $TOKEN"
```

El token dura 1 hora. Cualquier persona puede crear una cuenta de ciudadano con `POST /api/v1/auth/register`. Las de personal, por ahora, son solo las de ejemplo.

Los usuarios de ejemplo están en `src/main/resources/db/seed/afterMigrate.sql`, un callback de Flyway que se ejecuta en cada arranque con `dev` y no queda en el historial de migraciones. Por eso puedes arrancar con y sin `dev` sobre la misma base de datos.

**Si tu base de datos arrancó con `dev` antes de este cambio** (entre los PR #65 y el del callback), tiene en su historial la antigua migración `identity_seed_users`, y Flyway puede negarse a arrancar con `Detected applied migration not resolved locally`. Recréala una vez con `docker compose down -v` y haz `./mvnw clean` para borrar de `target/` el fichero antiguo.

### Esquema de la base de datos (Flyway)

El backend crea y actualiza el esquema al arrancar, con las migraciones de `src/main/resources/db/migration/` (ADR-0005). Hibernate solo comprueba que las entidades coinciden (`ddl-auto: validate`).

Si tu base de datos local la creó una versión anterior del backend (con `ddl-auto: update`), Flyway no arrancará sobre ella. Recréala una vez:

```bash
docker compose down -v
docker compose up -d
```

## Configuración (Twelve-Factor)

La configuración se lee de variables de entorno; `application.yml` define valores por defecto **solo para desarrollo**.

| Variable | Por defecto | Uso |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/urbanpulse` | URL JDBC del backend |
| `DB_USER` | `urbanpulse` | Usuario de PostgreSQL (backend y contenedor) |
| `DB_PASSWORD` | `urbanpulse` | Contraseña de PostgreSQL (backend y contenedor) |
| `DB_NAME` | `urbanpulse` | Nombre de la base de datos del contenedor |
| `SERVER_PORT` | `8080` | Puerto HTTP del backend |
| `JWT_SECRET` | **ninguno: obligatorio** | Secreto de firma de los tokens de acceso, de al menos 32 bytes. Sin él el backend no arranca. Los tests usan su propio valor de prueba, así que el CI no lo necesita |
| `URBANPULSE_STORAGE_PATH` | `./data/attachments` | Directorio de los adjuntos (se crea al arrancar). Sin volumen hasta que se dockerice el backend (deuda D-13) |
| `URBANPULSE_AUTO_CLOSE_DAYS` | `7` | Días que una incidencia sigue en `RESOLVED` sin reabrir antes de que la tarea la cierre (spec `lifecycle/006`) |
| `URBANPULSE_AUTO_CLOSE_CRON` | `0 0 3 * * *` | Cuándo corre la tarea de cierre automático: cron de Spring (segundo, minuto, hora, día, mes, día de la semana) en la zona horaria del servidor; `-` la desactiva |
| `SPRING_MAIL_HOST` | ninguno (en `dev`, `localhost`) | Servidor SMTP del correo de las notificaciones (ADR-0013). Sin él no se envía nada |
| `SPRING_MAIL_PORT` | `25` de Spring (en `dev`, `1025`) | Puerto del servidor SMTP |
| `SPRING_MAIL_USERNAME` | vacío | Usuario del SMTP. Es un secreto: solo en variables de entorno |
| `SPRING_MAIL_PASSWORD` | vacío | Contraseña del SMTP. Es un secreto: solo en variables de entorno, nunca en el repositorio ni en los logs |
| `URBANPULSE_MAIL_FROM` | `no-reply@urbanpulse.dev` | Remitente de los correos de las notificaciones |

Docker Compose lee automáticamente un `.env` en la raíz; para el backend, exporta las variables en tu shell o configúralas en el IDE.

Si cambias `DB_NAME`, actualiza también `DB_URL` para que coincidan.

## Modelo de ramas

Las ramas, los PR y los commits se describen en la sección "Git" de [AGENTS.md](../AGENTS.md#git), que es la fuente única.

## Tests e integración continua

- Local: `./mvnw -B verify`. Los tests de integración levantan su propio PostgreSQL 16 con Testcontainers (ADR-0005, ADR-0011), así que necesitan Docker arrancado, pero no `docker compose up`.
- CI: `.github/workflows/ci.yml` (detalles en ADR-0011).
  - Cuándo se ejecuta: en cada PR contra `develop` o `main` y en cada push a esas ramas.
  - Qué hace, en dos jobs en paralelo:
    - `build`: ejecuta `./mvnw -B verify` y comprueba que `.claude/` está sincronizado con `.agents/`.
    - `frontend`: ejecuta `npm ci`, `npm run lint` y `npm run build` en `frontend/`, con Node 22. Para comprobarlo en local antes de subir: `cd frontend && npm ci && npm run lint && npm run build`.
  - Dónde ver los resultados: el informe de tests aparece en la pestaña *Checks* del PR.
  - Si el CI falla: los informes de tests se descargan desde la ejecución, en la pestaña *Actions*, como artefacto `test-reports`.
- Entrega: cada push a `main` deja el `.jar` como artefacto `urbanpulse-backend-<commit>` durante 30 días. No hay despliegue automático.

### Check obligatorio en las ramas protegidas

Para que un PR en rojo no se pueda integrar, los checks `build` y `frontend` deben ser obligatorios en `develop` y en `main`. Lo configura una persona con permisos de administración del repositorio:

1. Abre *Settings → Branches* (o *Settings → Rules → Rulesets*) y edita la regla de la rama.
2. Activa *Require a pull request before merging* con 1 aprobación.
3. Activa *Require status checks to pass* y añade `build` y `frontend`.

GitHub solo ofrece checks que ya se han ejecutado alguna vez en el repositorio. Si el workflow cambia el id del job, hay que actualizar la regla.
