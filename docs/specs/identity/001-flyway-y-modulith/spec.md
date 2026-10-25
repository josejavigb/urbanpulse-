---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: []                  # habilitadora: no cierra ningún RF, activa ADR-0003 y ADR-0005 para todos los bloques
autor: Ignacio
fecha: 2026-10-25
---

# 001 · Activar Flyway y Spring Modulith

Issue: #38

## Objetivo

ADR-0003 (módulos verificados con Spring Modulith) y ADR-0005 (esquema con Flyway y `ddl-auto: validate`) están aceptados, pero no están en el `pom.xml`. Mientras tanto, según "Estado de implantación" en `AGENTS.md`, ningún bloque puede escribir migraciones, `ModularityTests` ni usar `@ApplicationModuleListener`.

Esta spec los activa para que cada tabla nueva nazca ya con su migración (P3 está empezando `StatusChange`, #27) y para que el CI compruebe las fronteras entre módulos.

## Alcance

- Incluye:
  - Flyway: `spring-boot-starter-flyway` y `flyway-database-postgresql`.
  - Una migración inicial que crea la tabla `incidents` tal como la define hoy la entidad `Incident`.
  - `spring.jpa.hibernate.ddl-auto: validate`.
  - Spring Modulith: el BOM `spring-modulith-bom`, `spring-modulith-starter-core`, `spring-modulith-events-api` (trae `@ApplicationModuleListener`, ver supuesto 5) y `spring-modulith-starter-test`.
  - `ModularityTests`, que ejecuta `ApplicationModules.of(BackendApplication.class).verify()` en el CI.
  - Borrar las carpetas vacías `config/`, `exception/` y `security/`, restos de la estructura por capas. El código de P1 irá en `identity/` y `shared/` (ADR-0003).
  - Documentación:
    - `AGENTS.md`, "Estado de implantación": quitar las prohibiciones y explicar cómo se escribe una migración.
    - Skills `testing` y `backend-module`: quitar los "llega con el PR de build de P1" y regenerar `.claude/`.
    - `README.md`: sin las carpetas borradas.
    - `docs/deployment.md`: el aviso de recrear la base de datos local.
    - `CHANGELOG.md`.
- Fuera de alcance:
  - El registro de publicaciones de eventos en base de datos (`spring-modulith-starter-jdbc`): lo propone ADR-0004, que sigue en `proposed`.
  - Datos de ejemplo para desarrollo (`db/seed/` con el perfil `dev`, ADR-0005): todavía no hay datos que sembrar.
  - Tablas de otros bloques que aún no existen: cada bloque escribe la migración de las suyas.
  - El test de contrato OpenAPI (#39).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test o una comprobación documentada en el PR.

1. Dada una base de datos vacía, cuando arranca la aplicación (test con Testcontainers), entonces Flyway aplica la migración inicial y `flyway_schema_history` registra una migración con éxito.
2. Dado el esquema creado por Flyway, cuando arranca la aplicación con `ddl-auto: validate`, entonces arranca sin errores: `BackendApplicationTest` y los tests de integración de `incidents` siguen en verde **sin modificarlos**, incluido `schema_afterStartup_matchesSpecColumns`, que comprueba los tipos y longitudes de las columnas.
3. Dada una entidad que no coincide con la migración (por ejemplo, una columna que la migración no crea), cuando arranca la aplicación, entonces falla en la validación del esquema. Se comprueba con un cambio temporal que no se sube, y la salida se pega en el PR.
4. Dada la estructura actual del código, cuando se ejecuta `ModularityTests`, entonces `verify()` pasa y detecta el módulo `incidents`.
5. Dado un paquete de otro módulo que usa una clase interna de `incidents` (por ejemplo, `incidents.domain.IncidentRepository`), cuando se ejecuta `ModularityTests`, entonces falla. Se comprueba con un cambio temporal que no se sube, y la salida se pega en el PR.
6. Cuando se ejecuta `./mvnw -B verify`, entonces todos los tests pasan y ninguno se ha borrado, desactivado ni debilitado.
7. Cuando el CI del PR se ejecuta, entonces la comprobación de que `.claude/` coincide con `.agents/` pasa (las skills se han regenerado).

## Contrato (ADR-0008)

Sin cambios: no se añade ni modifica ningún endpoint.

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.
- Queda disponible `@ApplicationModuleListener` para los bloques que lo necesiten (ver supuesto 5).
- Fuera de alcance: activar `@EnableAsync`. Sin ella, un `@ApplicationModuleListener` se ejecuta después del commit, pero en el mismo hilo de la petición. Lo decide la primera spec que publique un evento (por ejemplo, `IncidentCreated` de P2 o `IncidentStatusChanged` de P3).

## Datos (ADR-0005)

Migración nueva `src/main/resources/db/migration/V<yyyyMMddHHmm>__incidents_create_incidents.sql`, con la tabla `incidents` tal como la define hoy `incidents/domain/Incident.java`:

| Columna | Tipo | Nulo |
|---|---|---|
| `id` | `bigint`, identidad | No |
| `title` | `varchar(200)` | No |
| `description` | `varchar(5000)` | Sí |
| `category` | `varchar(100)` | Sí |
| `latitude` | `double precision` | No |
| `longitude` | `double precision` | No |
| `normalized_address` | `varchar(255)` | Sí |
| `status` | `varchar(255)` | No |
| `priority` | `varchar(255)` | Sí |
| `created_at` | `timestamp with time zone` | No |
| `updated_at` | `timestamp with time zone` | Sí |

A partir de esta spec, cada cambio de esquema es una migración nueva. Una migración ya fusionada en `develop` no se edita nunca.

`spring.flyway.out-of-order: true` (añadido tras la revisión del código): las migraciones se nombran por fecha en ramas paralelas, así que una rama puede traer una versión anterior a la última ya aplicada en una base de datos local. Sin esta opción, Flyway no arrancaría sobre esa base de datos.

## Impacto en otros módulos

- **P2 (incidents):** la migración inicial crea su tabla. Lo declaro aquí para que fernando la revise en el PR. Los cambios futuros de `incidents` (por ejemplo, las columnas de #33) los añade P2 con sus propias migraciones.
- **P3 (lifecycle):** `StatusChange` (issue #27) tendrá que llegar con su migración (`V<yyyyMMddHHmm>__lifecycle_create_status_changes.sql`). Se corrige la frase de "Datos" de `lifecycle/001`, que decía que no hacía falta migración; declarado para que lo revise josejavigb.
- **Todos:** las bases de datos locales actuales las creó `ddl-auto` y Flyway no arrancará sobre ellas. Hay que recrearlas una vez con `docker compose down -v` y `docker compose up -d`. A los tests no les afecta: Testcontainers crea una base de datos nueva en cada ejecución.
- **Todos:** `ModularityTests` hará fallar el CI si un módulo usa clases internas de otro o si hay ciclos entre módulos.

## Supuestos

- `[CONFIRMADO]` Spring Boot 4.0.5 gestiona las versiones de `spring-boot-starter-flyway` (Flyway 11.14.1) y `flyway-database-postgresql`: no hace falta fijarlas.
- `[CONFIRMADO]` Spring Boot no gestiona Spring Modulith: se importa `spring-modulith-bom` **2.0.9**, la última versión de la línea 2.0.x en Maven Central, la que ADR-0003 indica para Spring Boot 4.
- `[INFERIDO]` Spring Modulith 2.0.9 funciona con Spring Boot 4.0.5. Se comprueba en el primer paso del plan que lo añade.
- `[INFERIDO]` La migración reproduce el DDL que genera Hibernate para `Incident` en PostgreSQL, incluida la restricción `CHECK` de los valores de `status` si Hibernate la genera. Se obtiene generándolo y no escribiéndolo a mano, para que `validate` y el test de columnas de P2 coincidan.
- `[CONFIRMADO]` `spring-modulith-starter-core` **no** incluye `@ApplicationModuleListener`: está en `spring-modulith-events-api`, que se añade aparte (mismo BOM, sin versión). Corregido durante el paso 2 del plan: el supuesto inicial era que venía en el starter.
- `[CONFIRMADO]` No se usa `baseline-on-migrate`: daría por buena una tabla local creada por `ddl-auto` que podría no coincidir con la migración. Las bases de datos locales se recrean.
- `[CONFIRMADO]` Las carpetas `config/`, `exception/` y `security/` se borran: solo contienen `.gitkeep` y su sitio, según ADR-0003, son `identity/` y `shared/`. Lo ha decidido P1.

## Preguntas abiertas

Ninguna.
