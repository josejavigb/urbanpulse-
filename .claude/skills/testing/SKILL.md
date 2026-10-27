---
name: testing
description: "Cómo escribir y ejecutar los tests de UrbanPulse (unitarios, web, integración con Testcontainers, arquitectura, contrato OpenAPI, regresión y frontend). Úsala al añadir o modificar tests, al arreglar un bug o cuando un test falla."
---

# Testing en UrbanPulse

La estrategia está en ADR-0011; el esquema y Testcontainers, en ADR-0005; el contrato, en ADR-0008; las fronteras de módulo, en ADR-0003. Aquí, el cómo.

Ya están disponibles: `ModularityTests` (fronteras entre módulos, en el CI), `@ApplicationModuleTest` y `Scenario` de Spring Modulith (eventos), y `TestcontainersConfiguration` (PostgreSQL real).

## Qué test escribir

| Si cambias… | Test mínimo |
|---|---|
| Lógica de dominio (transición, cálculo, validación) | Unitario: JUnit 5 + AssertJ, **sin Spring** |
| Un endpoint | `@WebMvcTest`: éxito, 422/400, 401, 403 y 404/409 si aplica |
| Persistencia, consultas o eventos del bloque | `@SpringBootTest` + Testcontainers (`postgres:16`, sin H2; ADR-0005); `@ApplicationModuleTest` (ADR-0003) |
| Un bug | Test que lo reproduce, **antes** del arreglo, con `@Tag("regression")` |
| El contrato de la API | Regenerar `docs/api/openapi.json` con `OpenApiContractTest` |
| Una pantalla del frontend | Vitest + Testing Library, con la API simulada con MSW y la geolocalización simulada (ADR-0012) |

## Reglas

- **Nombre:** `metodo_condicion_resultado` (`create_withoutTitle_returns422`). Estructura given / when / then.
- **Errores:** comprueba el estado y el `code` del ProblemDetail (`jsonPath("$.code")`), no el texto. La validación es 422 `VALIDATION_ERROR`; 400 queda para `MALFORMED_REQUEST` (JSON roto, tipo incorrecto o parámetro obligatorio ausente) y para códigos de dominio como `INVALID_PAGE_TOKEN`.
- **Un comportamiento por test**, con datos mínimos creados en el propio test o en una factoría del módulo de test.
- **Sin `Thread.sleep`.** Para lo asíncrono, usa `Scenario` de Spring Modulith o Awaitility.
- **Mocks solo en las fronteras** (APIs externas, reloj). No mockees lo que estás probando, ni el repositorio en un test de integración.
- **Reloj inyectable** (`java.time.Clock`) en toda lógica que dependa del tiempo: ventana de duplicados, caducidad de observaciones.
- **Prohibido** `@Disabled`, borrar aserciones o relajarlas para que pase. Si el test está mal, explícalo y pregunta.
- **Evidencia:** pega el resumen real de la ejecución (`Tests run: N, Failures: 0, Errors: 0`).

## Comandos

```bash
./mvnw -B verify                                      # todo: unitarios, integración, contrato y arquitectura
./mvnw -Dtest=IncidentStatusTest test                 # una clase
./mvnw -Dtest='IncidentStatusTest#canTransitionTo*' test  # un método
./mvnw -Dgroups=regression test                       # solo regresión (@Tag)
./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test   # regenerar el contrato (cambio intencionado)
cd frontend && npm run lint && npm run build   # frontend (npm test cuando se configure Vitest)
```

Los tests de integración necesitan Docker en marcha (Testcontainers).

## Si un test está en rojo

1. Lee el error completo, no solo la primera línea.
2. Ejecuta solo ese test.
3. Decide si falla el código o el test, y corrige la **causa raíz**.
4. Ejecuta el módulo y después la suite completa.

Si el fallo no tiene relación con tu cambio, **para** y avisa: no lo "arregles" de paso.

Ejemplos de cada tipo de test: [reference.md](reference.md)
