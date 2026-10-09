# Despliegue

## Estado actual

Hoy UrbanPulse **solo se ejecuta en local**: la base de datos PostgreSQL 16 en Docker Compose y el backend Spring Boot en la máquina de cada persona. No hay entorno desplegado.

> **Pendiente de confirmar con el profesor:** el despliegue en un servidor público o en AWS. El stack menciona que AWS "llegará más adelante", pero no es una decisión tomada ni un hecho; no debe asumirse hasta confirmarlo.

## Requisitos

- Java 17
- Maven (o el wrapper, cuando exista)
- Docker con Docker Compose

## Arranque en local

1. (Opcional) Copia `.env.example` a `.env` para cambiar la configuración. Sin él se usan los valores por defecto de desarrollo.
2. Levanta la base de datos:

   ```bash
   docker compose up -d
   ```

3. Arranca el backend:

   ```bash
   mvn spring-boot:run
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

## Tests e integración continua

- Local: `mvn -B verify`
- CI: `.github/workflows/ci.yml` ejecuta `mvn -B verify` en cada push y PR a `main`.
- Los tests de integración con Testcontainers (ADR-0011) necesitan Docker disponible.
