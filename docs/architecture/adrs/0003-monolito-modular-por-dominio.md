---
status: accepted
date: 2026-10-03
---

# Organizar el backend como un monolito modular por dominio

## Contexto

- El enunciado fija un monolito Spring Boot + PostgreSQL y pide la solución más sencilla que cumpla los atributos de calidad medidos. Solo se añaden componentes cuando haya un problema observable.
- La propuesta de reparto (v12) divide el trabajo en 5 bloques (P1–P5) que se desarrollan en paralelo.
- **ADR-0001 (aceptado) decidió organizar el código por capas** (`controller/`, `service/`, `repository/`, `dto/`, `model/`), porque es la estructura vista en clase. Este ADR propone **sustituir esa parte** de ADR-0001; el resto (monolito, PostgreSQL, Docker) se mantiene.
- Motivo para revisarlo: con 5 bloques en paralelo, todos tocan las mismas carpetas, los conflictos son constantes y nada impide que un bloque use el repositorio de otro. Ya ha empezado a pasar: `IncidentController`, `IncidentService` y los DTO de P2 conviven en las mismas carpetas que usarán P1, P3, P4 y P5.
- Los apuntes (nivel 3 del C4) muestran precisamente una API modular con componentes por dominio.

## Opciones consideradas

1. Monolito por capas técnicas (ADR-0001, estructura actual).
2. Monolito modular: un paquete por módulo de dominio, con fronteras verificadas automáticamente.
3. Microservicios, uno por bloque.

## Decisión

Opción 2. Un único desplegable Spring Boot con estos módulos bajo `com.urbanpulse.backend`:

| Módulo | Bloque | Entidades principales | RF |
|---|---|---|---|
| `identity` | P1 | User, Category, Department, AuditLog | RF01, RF02, RF18, RF19 |
| `incidents` | P2 | Incident, Attachment | RF03–RF06, RF13 |
| `lifecycle` | P3 | StatusChange, Assignment, Notification | RF09–RF12, RF14 |
| `search` | P4 | DuplicateCandidate | RF07, RF08, RF15–RF17 |
| `urbancontext` | P5 | UrbanAsset, UrbanContext, ExternalObservation | RF21–RF24, RF26 |
| `shared` | transversal | Errores (ProblemDetail), X-Request-ID, utilidades geo | — |

`shared` lo mantiene P1, salvo `shared.geo`, que lo mantiene P5 (ver ADR-0006).

Reglas:

1. **API pública = paquete raíz del módulo.** Contiene el servicio de fachada, los eventos y los DTO que intercambia con otros módulos. Los subpaquetes (`web`, `domain`, `persistence`…) son internos.
2. Un módulo **nunca** usa entidades ni repositorios de otro. En JPA se guarda el id (`Long incidentId`), no se navega con `@ManyToOne` entre módulos.
3. Sin dependencias cíclicas. Dependencias permitidas al empezar:
   - `incidents` → `identity`
   - `lifecycle` → `incidents`, `identity`
   - `search` → `incidents`
   - `urbancontext` → `incidents` (solo para escuchar sus eventos, ver ADR-0004)
   - todos → `shared`
4. Las reglas se verifican con **Spring Modulith** (línea 2.0.x, compatible con Spring Boot 4). Un test ejecuta `ApplicationModules.of(BackendApplication.class).verify()` y, si alguien rompe una frontera, el CI falla.

## Consecuencias

- (+) Cada bloque trabaja en su paquete y apenas hay colisiones. Las responsabilidades quedan claras.
- (+) Las fronteras quedan listas por si, ya en AWS, se mide la necesidad de extraer un servicio.
- (−) Hay que reorganizar la base actual. Hoy es poco código: `Incident`, `IncidentStatus`, su repositorio, `IncidentService`, `IncidentController` y 2 DTO pasan a `incidents/`. Cuanto más se espere, más cuesta.
- Este ADR sustituye la decisión de organización por capas de `ADR-0001`. El resto de decisiones de `ADR-0001` permanece vigente salvo que otro ADR indique lo contrario..
- (−) Exige disciplina: el atajo de inyectar el repositorio de otro módulo está prohibido, y el test lo detecta.
- (−) Añade la dependencia `spring-modulith-starter-core` y `spring-modulith-starter-test` en test.

## Verificación

- Test de arquitectura con Spring Modulith `verify()` en `src/test/java/.../ModularityTests.java`.
- Vista de componentes `Componentes` en `workspace.dsl`.
