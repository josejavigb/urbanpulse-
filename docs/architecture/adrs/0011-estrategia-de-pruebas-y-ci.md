---
status: proposed
date: 2026-10-03
---

# Adoptar una pirámide de pruebas automatizadas con CI como puerta de integración

## Contexto

- El enunciado pide que cada cambio relevante actualice el C4, un ADR y **las pruebas**.
- Trabajamos con asistentes de IA que tienden a dar por terminada una tarea cuando "parece" funcionar. Necesitan una comprobación ejecutable que diga sí o no.
- Somos 5 personas integrando en unas 3 semanas, y hoy el repositorio no tiene `src/test` ni Maven Wrapper.

## Opciones consideradas

1. Pruebas manuales con Postman o Swagger UI.
2. Pruebas automatizadas, ejecutadas a criterio de cada persona.
3. Pirámide de pruebas automatizadas y CI obligatoria para integrar en `main`.

## Decisión

Opción 3.

| Nivel | Qué cubre | Herramienta | Cuándo es obligatorio |
|---|---|---|---|
| Unitarias | Lógica de dominio pura: transiciones de estado, `shared.geo`, cursor, validaciones | JUnit 5, AssertJ, Mockito | Siempre que haya lógica |
| Web (slice) | Códigos HTTP, `Location`, ProblemDetail, validación, 401/403 | `@WebMvcTest` + MockMvc | Cada endpoint |
| Integración de módulo | El módulo con base de datos real y sus eventos | `@ApplicationModuleTest` + Testcontainers `postgres:16` | Cada módulo |
| Arquitectura | Fronteras entre módulos (ADR-0003) | Spring Modulith `verify()` | Un test global |
| Contrato | Snapshot del OpenAPI (ADR-0008) | `@SpringBootTest` | Un test global |
| Regresión | Todo bug arreglado tiene un test que lo reproducía, escrito **antes** del arreglo | Cualquiera de los anteriores + `@Tag("regression")` | Cada bug |
| Frontend | Pantallas y flujos con la API simulada | Vitest + Testing Library + MSW | Cada pantalla |
| E2E de humo (opcional en v1) | Crear incidencia y validarla, de punta a punta | Playwright | Antes de la demo |

- **La suite completa es la batería de regresión** y se ejecuta en cada PR.
- El test de arquitectura y `@ApplicationModuleTest` dependen de ADR-0003 (Spring Modulith). Sin él, los tests de integración usan `@SpringBootTest` + Testcontainers, y las reglas por capas pueden comprobarse con ArchUnit.
- Las transiciones de estado se prueban con tablas (`@ParameterizedTest`) que cubren tanto las permitidas como las prohibidas.
- CI con GitHub Actions (`.github/workflows/ci.yml`) en cada PR y en cada push a `main`:
  - Backend: `mvn -B verify`, que incluye unitarias, integración, arquitectura y contrato.
  - Frontend: `npm ci`, `npm run lint`, `npm test`, `npm run build`.
- Solo se integra en `main` con el CI en verde y al menos 1 revisión humana.
- DevSecOps mínimo: Dependabot semanal para dependencias de Maven, npm y Actions. Los secretos nunca se suben al repositorio (`.env` está en `.gitignore`).
- JaCoCo genera un informe de cobertura informativo, sin umbral obligatorio en la v1.

## Consecuencias

- (+) Cualquier regresión se detecta en el PR que la introduce, no al juntar las partes.
- (+) Las IAs tienen una comprobación objetiva (`mvn verify`, `npm test`) para cerrar su propio ciclo.
- (−) Testcontainers necesita Docker, tanto en local como en CI (los runners de GitHub lo tienen).
- (−) El CI tarda unos minutos por PR.
- (−) Hay que añadir el Maven Wrapper (`mvn wrapper:wrapper`) para que todos usen la misma versión de Maven.
