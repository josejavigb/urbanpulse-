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

## Configuración (Twelve-Factor)

La configuración se lee de variables de entorno; `application.yml` define valores por defecto **solo para desarrollo**.

| Variable | Por defecto | Uso |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/urbanpulse` | URL JDBC del backend |
| `DB_USER` | `urbanpulse` | Usuario de PostgreSQL (backend y contenedor) |
| `DB_PASSWORD` | `urbanpulse` | Contraseña de PostgreSQL (backend y contenedor) |
| `DB_NAME` | `urbanpulse` | Nombre de la base de datos del contenedor |
| `SERVER_PORT` | `8080` | Puerto HTTP del backend |

Docker Compose lee automáticamente un `.env` en la raíz; para el backend, exporta las variables en tu shell o configúralas en el IDE.

Si cambias `DB_NAME`, actualiza también `DB_URL` para que coincidan.

## Modelo de ramas

- Cada funcionalidad o arreglo se hace en una rama corta con el tipo delante y en inglés: `feature/<descripcion-en-kebab-case>`, `fix/<descripcion-en-kebab-case>`, `docs/<descripcion-en-kebab-case>`, `refactor/<descripcion-en-kebab-case>` o `test/<descripcion-en-kebab-case>`. Ejemplo: `feature/create-incident`.
- Esa rama se integra con un PR **contra `develop`**, no contra `main`. Para integrarlo hace falta el CI en verde y 1 revisión.
- `develop` es la rama de integración: acumula el trabajo ya revisado del equipo.
- `main` recibe el contenido de `develop` cuando corresponde (una entrega o un hito estable), también mediante PR. Nunca se hace push directo a `main` ni a `develop`.
- Excepción: `hotfix/<descripcion-en-kebab-case>` sale de `main`, va por PR a `main` y después se lleva a `develop` con otro PR (`main → develop`).

## Tests e integración continua

- Local: `./mvnw -B verify`. Los tests de integración levantan su propio PostgreSQL 16 con Testcontainers (ADR-0005, ADR-0011), así que necesitan Docker arrancado, pero no `docker compose up`.
- CI: `.github/workflows/ci.yml` (detalles en ADR-0011).
  - Cuándo se ejecuta: en cada PR contra `develop` o `main` y en cada push a esas ramas.
  - Qué hace: ejecuta `./mvnw -B verify` y comprueba que `.claude/` está sincronizado con `.agents/`.
  - Dónde ver los resultados: el informe de tests aparece en la pestaña *Checks* del PR.
  - Si el CI falla: los informes de tests se descargan desde la ejecución, en la pestaña *Actions*, como artefacto `test-reports`.
- Entrega: cada push a `main` deja el `.jar` como artefacto `urbanpulse-backend-<commit>` durante 30 días. No hay despliegue automático.

### Check obligatorio en las ramas protegidas

Para que un PR en rojo no se pueda integrar, el check `build` debe ser obligatorio en `develop` y en `main`. Lo configura una persona con permisos de administración del repositorio:

1. Abre *Settings → Branches* (o *Settings → Rules → Rulesets*) y edita la regla de la rama.
2. Activa *Require a pull request before merging* con 1 aprobación.
3. Activa *Require status checks to pass* y añade `build`.

GitHub solo ofrece checks que ya se han ejecutado alguna vez en el repositorio. Si el workflow cambia el id del job, hay que actualizar la regla.
