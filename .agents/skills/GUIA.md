# Guía de uso de cada skill

Qué hace cada una, cuándo se activa y cómo pedírsela. La instalación de las externas está en [CATALOG.md](CATALOG.md).

**Regla de convivencia:** para las funcionalidades de UrbanPulse manda `feature-workflow`, junto con `AGENTS.md`. Las skills externas ayudan en tareas concretas (depurar, revisar, simplificar), pero no sustituyen nuestras plantillas ni nuestras rutas.

Cómo invocarlas a mano:

| Herramienta | Skills del proyecto | Skills de un plugin |
|---|---|---|
| Claude Code | `/feature-workflow` | `/<plugin>:<skill>`, por ejemplo `/agent-skills:review`. Escribe `/` y el autocompletado te da el nombre exacto |
| Codex | `$feature-workflow` | `$nombre-skill` |
| Gemini CLI | Pídela por su nombre: "usa la skill feature-workflow" | Igual |

En todas, si la descripción encaja con lo que pides, la IA la carga sola.

---

## Skills del proyecto (en el repo, sin instalar nada)

### `feature-workflow`: spec → plan → build → test

- **Para qué:** cualquier funcionalidad, endpoint o pantalla que toque más de un fichero. Es el flujo de trabajo del equipo.
- **Qué hace:**
  1. Escribe `docs/specs/<modulo>/NNN-slug/spec.md` y **para**.
  2. Escribe `plan.md` y **para**.
  3. Implementa un paso cada vez, con tests.
  4. Hace la revisión final con la tabla criterio → test.
- **Cómo:**

  ```
  /feature-workflow Bloque P2, RF03 + RF04: registrar incidencia con GPS. Empieza por la spec.
  ```

  En Claude, mejor en **plan mode** (Shift+Tab) durante la spec y el plan. Para el build, abre una sesión nueva (`/clear`) que solo lea `spec.md` y `plan.md`.
- **No lo uses** para una errata o un cambio de una línea.

### `backend-module`: convenciones Java/Spring

- **Para qué:** se activa sola al tocar `src/main/java`. Recuerda la estructura por módulos (ADR-0003), la propiedad por bloque, los DTO `record`, ProblemDetail, los eventos y el control de rol.
- **Cómo:** suele bastar con que se active sola. Para una revisión explícita: `/backend-module revisa IncidentService contra nuestras convenciones`.
- **Ojo:** lo marcado **[si 0007]** o **[si 0004]** no se aplica mientras esos ADR sigan en propuesta. Flyway y Spring Modulith llegan con el PR de build de P1 (`AGENTS.md`, "Estado de implantación"); Testcontainers ya está disponible.

### `frontend-feature`: React Native + TS

- **Para qué:** pantallas en `frontend/`: tipos generados del OpenAPI, GPS, cámara o galería y tests con Jest + React Native Testing Library. Los mapas quedan fuera de la v1.
- **Cómo:** `/frontend-feature pantalla "Reportar incidencia": GPS con accuracyMeters, foto opcional, envío al endpoint de P2`.
- **Ojo:** crear `frontend/` desde cero es una spec propia, no algo de pasada. Quién la hace: **[PENDIENTE]**, el equipo aún no lo ha asignado.

### `testing`: qué test escribir y cómo

- **Para qué:** al escribir o arreglar tests y, sobre todo, ante un bug.
- **Cómo:**

  ```
  /testing Bug: al paginar se repite una incidencia. Escribe primero el test de regresión y enséñame que falla.
  ```

- Tiene ejemplos de los tipos de test (tabla de transiciones, geo, web con 401/403/422, integración con Testcontainers, instantánea OpenAPI y pantalla con Jest + React Native Testing Library) en `reference.md`.

### `adr`: decisiones de arquitectura

- **Para qué:** cuando alguien quiere meter una tecnología nueva o cambiar cómo se comunican los bloques.
- **Cómo:** `/adr Propón un ADR para usar PostGIS: contexto medible, al menos 2 opciones y criterio de revisión`. Además de crear el fichero, actualiza el índice y `workspace.dsl` si cambia la estructura.

### Subagente `spec-verifier` (solo Claude)

- **Para qué:** revisión independiente al terminar el build. Lee la spec y el diff, busca un test por cada criterio, comprueba la propiedad entre bloques y ejecuta `./mvnw -B verify`. No modifica nada.
- **Cómo:** `Usa el subagente spec-verifier con docs/specs/incidents/001-registrar-incidencia/spec.md`, o `@"spec-verifier (agent)"`.

---

## Skills incluidas en Claude Code (sin instalar nada)

| Comando | Cuándo |
|---|---|
| `/code-review` | Antes de abrir el PR. Revisa el diff en un contexto limpio, buscando bugs |
| `/verify` | Para arrancar la app y comprobar que el cambio funciona de verdad |
| `/debug` | Cuando estés atascado con un error que no entiendes |

---

## Skills externas (se instalan una vez, a nivel de usuario)

### `agent-skills` (Addy Osmani): proceso de ingeniería

- **Qué aporta:** 25 skills que la IA carga cuando encajan, más comandos de ciclo de vida. Las que más os van a servir:

| Skill o comando | Úsala para… |
|---|---|
| `debugging-and-error-recovery` (sola) | Fallos: reproducir, aislar, reducir, arreglar y proteger con un test |
| `test-driven-development` (sola) | Escribir el test antes que el código en la lógica de dominio (transiciones, geo) |
| `interview-me` | Que te pregunte de una en una lo que falta antes de cerrar una spec difícil (por ejemplo, el ciclo de vida de P3) |
| `api-and-interface-design` | Revisar un contrato de endpoints antes de implementarlo |
| `security-and-hardening` | P1: login, JWT, validación de entrada y secretos |
| `/agent-skills:review` | Revisión en 5 ejes del diff, complementaria a `/code-review` |
| `/agent-skills:code-simplify` | Reducir la complejidad sin cambiar el comportamiento |

- **No uses** `/agent-skills:spec` ni `/agent-skills:plan` para funcionalidades del proyecto: generan otro formato y otras rutas. Para eso está `feature-workflow`.
- **Coste:** sus descripciones ocupan contexto en cada sesión. Mira cuánto con `claude plugin details agent-skills`.

### `ponytail`: la solución más pequeña que funcione

- **Qué hace:** está siempre activo. Antes de escribir código, la IA recorre una escalera: ¿hace falta?, ¿ya existe?, ¿lo da la librería estándar?, ¿una dependencia ya instalada?, ¿una línea? Nunca recorta validación, seguridad ni accesibilidad.
- **Comandos** (en Claude, con el prefijo `/ponytail:`):

| Comando | Para qué |
|---|---|
| `/ponytail full` | Nivel por defecto recomendado. También existen `lite`, `ultra` y `off` |
| `/ponytail-review` | Antes del PR: lista de lo que sobra en tu diff |
| `/ponytail-audit` | De vez en cuando: sobreingeniería en todo el repo |
| `/ponytail-debt` | Recoge los atajos que dejaste anotados como `ponytail:` para no olvidarlos |

- **Ojo:** "mínimo" no significa "sin tests". `AGENTS.md` exige tests y manda sobre ponytail.

### LSP: `typescript-lsp` (y `jdtls-lsp`, opcional)

- **Qué hace:** después de cada edición, Claude ve los errores de compilación y de tipos (`Found N new diagnostic issues`) y navega por símbolos. No se invoca: funciona solo.
- **`jdtls-lsp` en Windows** exige instalar el binario de Eclipse JDT.LS a mano. Si te da guerra, sáltatelo: `./mvnw -B verify` y tu IDE ya cubren los errores de Java.

### `frontend-design` (opcional, quien haga pantallas)

- **Qué hace:** se activa sola en trabajo de interfaz y evita el aspecto genérico de "app hecha por IA".
- **Cómo:** describe la intención, no solo los componentes. Por ejemplo: "pantalla de reporte para usarla de pie en la calle con una mano: botones grandes, contraste alto, un solo paso visible".

### `security-guidance` (opcional, sobre todo P1)

- **Qué hace:** avisa de patrones peligrosos al editar, revisa el diff con un modelo al terminar cada turno y analiza cada `git commit` en busca de IDOR, saltos de autenticación, inyección o secretos.
- **Ojo:** esa revisión extra **consume tu cuota del plan Pro** en cada turno, y necesita Python. Actívalo cuando trabajes en seguridad o antes del PR, y desactívalo después (`claude plugin disable security-guidance@claude-plugins-official`).
