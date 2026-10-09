---
status: accepted
date: 2026-10-03
---

# Versionar el esquema de PostgreSQL con migraciones Flyway

## Contexto

- PostgreSQL viene dado por el enunciado. Usamos la versión 16 en `docker-compose.yml`.
- **ADR-0001 (aceptado) decidió `ddl-auto: update`** mientras el modelo está en construcción, y anticipó migrar a Flyway o Liquibase más adelante. Este ADR propone **adelantar esa migración ahora** y sustituir esa parte de ADR-0001.
- La propuesta v12 dice que la base de datos "la vamos montando con Claude según lo que necesite cada bloque". Eso significa 5 personas y varias IAs cambiando el esquema a la vez.
- `ddl-auto: update` no borra ni renombra columnas, no deja historial, no es reproducible y produce esquemas distintos en cada máquina. Para los tests de integración necesitamos un esquema idéntico en local y en CI.

## Opciones consideradas

1. `ddl-auto: update` (actual).
2. Flyway con migraciones SQL.
3. Liquibase (changelogs XML/YAML/SQL).

## Decisión

Opción 2, por ser SQL plano y lo más simple.

- Dependencias para Boot 4: `spring-boot-starter-flyway` y, en runtime, `org.flywaydb:flyway-database-postgresql`.
- `spring.jpa.hibernate.ddl-auto: validate`. Hibernate comprueba el esquema, pero no lo modifica.
- Las migraciones van en `src/main/resources/db/migration/`, con nombre `V<yyyyMMddHHmm>__<modulo>_<descripcion>.sql`. Ejemplo: `V202610051030__incidents_create_incidents.sql`. El timestamp evita colisiones de número entre 5 personas.
- **Una migración ya aplicada en `main` no se edita nunca.** Para corregirla se crea otra.
- Cada módulo solo crea o altera sus propias tablas. Nombres de tabla en plural y snake_case (`incidents`, `status_changes`).
- Los datos de ejemplo para desarrollo van en `src/main/resources/db/seed/` y solo se cargan con el perfil `dev` (`spring.flyway.locations`).
- Los tests de integración usan **Testcontainers con `postgres:16`**, la misma imagen que docker-compose. No se usa H2.

## Consecuencias

- (+) El esquema es reproducible, tiene historial y se revisa en el PR.
- (+) Lo que pasa en CI pasa en local.
- (−) Hay que escribir SQL; las IAs ayudan, pero cada migración se revisa.
- (−) Si dos ramas crean la misma tabla, el conflicto aparece al integrar. Se resuelve coordinando en la spec del módulo.
- Por qué ahora y no después: hoy hay 1 tabla. Cuando los 5 bloques hayan creado las suyas con `update`, pasar a Flyway exigirá reconstruir a mano el esquema real de cada máquina.
- Si se acepta, ADR-0001 pasa a `status: accepted (gestión del esquema sustituida por 0005)`.

## Verificación

- Arrancar con `ddl-auto: validate` falla si el esquema no coincide con las entidades.
- Los tests de integración aplican todas las migraciones desde cero en cada ejecución.
