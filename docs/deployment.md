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
2. Levanta la base de datos:

   ```bash
   docker compose up -d
   ```

3. Arranca el backend:

   ```bash
   ./mvnw spring-boot:run
   ```

4. Swagger UI: http://localhost:8080/swagger-ui.html

Para parar la base de datos: `docker compose down` (añade `-v` para borrar también los datos).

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
| `URBANPULSE_STORAGE_PATH` | `./data/attachments` | Directorio de los adjuntos (se crea al arrancar). Sin volumen hasta que se dockerice el backend (deuda D-13) |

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
