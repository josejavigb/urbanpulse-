# Plan · identity/001 · Activar Flyway y Spring Modulith

Spec: [spec.md](spec.md) · Issue: #38 (`Closes #38`) · Rama: `feature/flyway-modulith`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

### 0. Línea base

- Ejecutar `./mvnw -B verify` antes de tocar nada, para saber de qué estado partimos (en `develop` hay 131 tests en verde).
- Spec en `estado: aprobada`.
- Verificar: `./mvnw -B verify`.
- [x] Hecho (línea base: 131 tests, 0 fallos)

### 1. Flyway, migración inicial y `ddl-auto: validate`

- Ficheros:
  - `pom.xml`: `spring-boot-starter-flyway` y `org.flywaydb:flyway-database-postgresql` (`runtime`), sin versión: las gestiona Spring Boot.
  - `src/main/resources/db/migration/V<yyyyMMddHHmm>__incidents_create_incidents.sql`, con la fecha y hora en que se cree.
  - `src/main/resources/application.yml`: `ddl-auto: validate`.
  - `src/test/java/com/urbanpulse/backend/DatabaseMigrationTest.java` (nuevo).
- Cómo se escribe la migración: no a mano. Se genera el DDL de Hibernate para `Incident` con una ejecución local que no se sube: `BackendApplicationTest` con `ddl-auto: create` y `jakarta.persistence.schema-generation.scripts.action=create`. Se copia a la migración y se revisa contra la tabla de "Datos" de la spec. Si Hibernate genera la restricción `CHECK` de `status`, se incluye (supuesto 4).
- Test que lo demuestra:
  - `DatabaseMigrationTest.migrate_onEmptyDatabase_appliesInitialMigration` (criterio 1): con Testcontainers, `flyway_schema_history` tiene una única fila, con éxito y con la versión de la migración.
  - `BackendApplicationTest` y `IncidentApiIntegrationTest.schema_afterStartup_matchesSpecColumns`, sin tocarlos (criterio 2). `validate` comprueba que existen las columnas y sus tipos, y el test de P2 comprueba además las longitudes y los nulos.
  - Comprobación temporal, que no se sube (criterio 3): añadir un campo a `Incident` y ver que la aplicación no arranca por la validación del esquema. Se pega la salida en el PR y se revierte.
- Verificar: `./mvnw -Dtest=DatabaseMigrationTest test` y después `./mvnw -B verify`.
- [x] Hecho (132 tests, 0 fallos. Migración `V202610250357__incidents_create_incidents.sql`, con el `CHECK` de `status` que genera Hibernate. Criterio 3: `Schema validation: missing column [temporary_check_column] in table [incidents]`)

### 2. Spring Modulith y `ModularityTests`

- Ficheros:
  - `pom.xml`: en `dependencyManagement`, importar `org.springframework.modulith:spring-modulith-bom:2.0.9` (con una propiedad `spring-modulith.version`). En `dependencies`, `spring-modulith-starter-core`, `spring-modulith-events-api` y `spring-modulith-starter-test` (`test`).
  - `src/test/java/com/urbanpulse/backend/ModularityTests.java` (nuevo).
- Comprobaciones al añadirlo:
  - `./mvnw -B -q test-compile` compila con Spring Boot 4.0.5 (supuesto 3).
  - `./mvnw -B dependency:tree -Dincludes=org.springframework.modulith` muestra la API de eventos, que trae `@ApplicationModuleListener` (supuesto 5).
- Test que lo demuestra:
  - `ModularityTests.modules_currentStructure_respectBoundaries` (criterio 4): `ApplicationModules.of(BackendApplication.class).verify()`.
  - `ModularityTests.modules_currentStructure_includeIncidents` (criterio 4): el módulo `incidents` aparece en `ApplicationModules`.
  - Comprobación temporal, que no se sube (criterio 5): una clase en otro paquete (por ejemplo, `com.urbanpulse.backend.lifecycle`) que usa `incidents.domain.IncidentRepository`. `verify()` debe fallar. Se pega la salida en el PR y se borra.
- Verificar: `./mvnw -Dtest=ModularityTests test` y después `./mvnw -B verify`.
- [x] Hecho (134 tests, 0 fallos. Supuesto 5 corregido: `@ApplicationModuleListener` está en `spring-modulith-events-api`, que se añade aparte (opción A, aprobada). Criterio 5: `Module 'lifecycle' depends on non-exposed type com.urbanpulse.backend.incidents.domain.IncidentRepository within module 'incidents'!`)

### 3. Borrar las carpetas de la estructura por capas

- Ficheros:
  - Borrar `src/main/java/com/urbanpulse/backend/{config,exception,security}/.gitkeep`, y con ellos las carpetas.
  - `README.md`: quitar esas tres carpetas de "Estructura" y decir que P1 usará `identity/` y `shared/`.
- Test que lo demuestra: `ModularityTests` sigue en verde y `git ls-files src/main/java/com/urbanpulse/backend` no muestra esas carpetas.
- Verificar: `./mvnw -Dtest=ModularityTests test`.
- [x] Hecho (`ModularityTests` en verde. El README también lista `db/migration/`)

### 4. Documentación

- Ficheros:
  - `AGENTS.md`:
    - "Estado de implantación": quitar las prohibiciones. En su lugar, cómo se escribe una migración (nombre, una por cambio, nunca editar una ya fusionada) y que cada tabla nueva llega con la suya.
    - "Convenciones → Base de datos" y "Tests": quitar los "hasta que P1 lo implante" y "llegan con el PR de build de P1". `OpenApiContractTest` sigue pendiente, pero ahora de #39.
  - Skills, en `.agents/` (no en `.claude/`):
    - `backend-module/SKILL.md`: las líneas sobre Flyway y Modulith pendientes, las reglas 1 (propiedad), 9 (eventos: ya con `@ApplicationModuleListener`) y 10 (esquema).
    - `backend-module/references/examples.md`: el comentario de `@ApplicationModuleListener`.
    - `testing/SKILL.md` y `testing/reference.md`: `ModularityTests` y `@ApplicationModuleTest` ya disponibles.
    - `feature-workflow/SKILL.md`: el paso 1 del orden del backend.
    - `GUIA.md` y `.agents/claude/agents/spec-verifier.md`: las menciones al PR de build de P1.
  - Regenerar `.claude/` con `bash .agents/scripts/sync-claude.sh`.
  - `docs/deployment.md`: aviso de recrear la base de datos local con `docker compose down -v`, y explicación de que el esquema lo crea Flyway al arrancar.
  - `CHANGELOG.md`: entrada en `[Unreleased]` → `Changed`.
- Test que lo demuestra (criterio 7):
  - `bash .agents/scripts/sync-claude.sh && git status --porcelain .claude` no muestra cambios sin añadir, que es la misma comprobación que hace el CI.
  - `git grep -n "PR de build de P1"` no devuelve resultados.
- Verificar: los dos comandos anteriores.
- [x] Hecho (comprobación de `.claude/` en verde y sin menciones al PR de build de P1. Las dos que quedan en `incidents` se refieren al manejador de errores, #40)

### 5. Revisión final y PR

- `./mvnw -B verify` completo (criterio 6).
- Subagente `spec-verifier` con la ruta de la spec y, después, `/code-review` sobre el diff (`CLAUDE.md`).
- Spec en `estado: implementada`.
- Texto del PR: lo preparo y tú lo abres desde la web contra `develop`, con `Closes #38`. Incluye las salidas de las comprobaciones temporales de los criterios 3 y 5, y el aviso a P2 (revisar la migración de `incidents`) y a P3 (`StatusChange` necesitará migración).
- [x] Hecho (`spec-verifier`: LISTO, sin hallazgos críticos. `/code-review`: ver "Cambios tras la revisión")

## Cambios tras la revisión

Aprobados por la persona tras el `spec-verifier` y `/code-review`:

- `README.md`: la nota de `ddl-auto: update` pasa a describir Flyway.
- `spring.flyway.out-of-order: true`. Comprobado con una base de datos que se conserva entre arranques: sin la opción, una migración de fecha anterior a la última aplicada hace fallar el arranque (`Detected resolved migration not applied to database`); con ella, se aplica.
- `DatabaseMigrationTest`: ya no exige una única migración (habría fallado con la segunda de cualquier bloque). Test nuevo `statusCheckConstraint_afterMigrations_allowsEveryIncidentStatus`: compara `IncidentStatus` con la restricción `CHECK`, que `validate` no comprueba. Comprobado que falla al añadir un valor temporal al enum.
- `lifecycle/001` (P3): la frase de "Datos" ahora pide la migración de `status_changes`.
- Skills: aviso de `@EnableAsync` en el ejemplo de listener, y frase y ejemplo de `ModularityTests` de `testing/reference.md` iguales al código real.
- Se mantiene `spring-modulith-starter-core`, porque lo piden ADR-0003 y la spec.

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 135, Failures: 0, Errors: 0, Skipped: 0` · `BUILD SUCCESS` (131 de develop + 2 de `DatabaseMigrationTest` + 2 de `ModularityTests`)
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `DatabaseMigrationTest.migrate_onEmptyDatabase_appliesAllMigrationsIncludingIncidents`
  - Criterio 2 → `BackendApplicationTest`, `IncidentApiIntegrationTest.schema_afterStartup_matchesSpecColumns` y el resto de tests de `incidents`, sin cambios
  - Criterio 3 → comprobación temporal del paso 1, con la salida en el PR
  - Criterio 4 → `ModularityTests.modules_currentStructure_respectBoundaries` y `modules_currentStructure_includeIncidents`
  - Criterio 5 → comprobación temporal del paso 2, con la salida en el PR
  - Criterio 6 → `./mvnw -B verify`
  - Criterio 7 → comprobación de `.claude/` del CI
- [x] `docs/api/openapi.json` regenerado, si cambió el contrato: no aplica, no cambia ningún endpoint.
- [x] `workspace.dsl` y ADR actualizados, si cambió la estructura: no aplica, se implantan ADR-0003 y ADR-0005 tal como están.

## ¿Qué haría fallar esto?

- **La migración no coincide con la entidad** (un tipo, una longitud o un nulo distinto) → la aplicación no arranca con `validate`, y lo que `validate` no comprueba (longitudes) lo detecta `schema_afterStartup_matchesSpecColumns`.
- **Otra PR añade una entidad antes que esta** (por ejemplo, `StatusChange` de P3, #27) → su tabla no tendría migración y `develop` dejaría de arrancar con `validate`. Se detecta al traer `develop` a esta rama antes de pedir review: si ya hay entidades nuevas, se añade su migración aquí, declarada para que la revise su dueño.
- **Spring Modulith 2.0.9 no es compatible con Spring Boot 4.0.5** → falla la compilación o el arranque de `ModularityTests` en el paso 2. Se probaría una versión 2.0.x anterior y, si ninguna funciona, se para y se replantea.
- **`verify()` falla con el código actual** (por ejemplo, por un ciclo o por una dependencia que no vemos) → se para y se revisa con su dueño antes de cambiar código de otro bloque.
- **Las bases de datos locales del equipo** → Flyway se niega a arrancar sobre un esquema que no creó él. Se detecta en local, y se avisa en el PR, en `docs/deployment.md` y al equipo.

## Riesgos y notas

- `IncidentService.create` recibe `web.IncidentCreateRequest`, que es interno. `verify()` no lo marca, porque solo comprueba dependencias entre módulos distintos, así que no afecta a esta spec. Ya se sugirió en la review del #24.
- `TestcontainersConfiguration` está en el paquete raíz de los tests y Modulith solo analiza el código de `src/main`, así que no aparece como módulo.
