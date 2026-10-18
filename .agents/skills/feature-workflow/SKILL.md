---
name: feature-workflow
description: "Flujo spec → plan → build → test de UrbanPulse. Úsala al empezar cualquier funcionalidad, endpoint, pantalla o cambio que toque más de un fichero o un contrato, o cuando pidan una spec, un plan o \"implementa X\"."
---

# Flujo de una funcionalidad: spec → plan → build → test

Objetivo: cambios pequeños, modulares y verificados. No es burocracia: una spec cabe en una página y un plan, en media.

## 0. Antes de empezar

- Identifica el **bloque** (tabla en `AGENTS.md`) y los **RF**. Si la tarea abarca varios bloques, divídela en una spec por bloque.
- **Crea el Issue** en GitHub: label `block: <módulo>`, prioridad, asignado, añadido al Project y al milestone en curso. Cambio trivial: no hace falta.
- Lee solo lo necesario: los `Service` de los bloques implicados, los ADR que apliquen y las specs anteriores en `docs/specs/<modulo>/`.
- **Busca si ya existe** algo reutilizable en el proyecto. No dupliques.

## 1. Spec: qué y por qué

Crea `docs/specs/<modulo>/<NNN>-<slug>/spec.md` a partir de [templates/spec.md](templates/spec.md). `NNN` es el siguiente número libre del módulo.

- Los criterios de aceptación se escriben como **Dado / Cuando / Entonces**. Cada uno se convertirá en al menos un test.
- La spec incluye el contrato (endpoints, DTO y errores según ADR-0008), los eventos, los cambios de datos y el impacto en otros módulos.
- Marca cada supuesto como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Lo que no sepas va a "Preguntas abiertas": no lo inventes. Una spec con algún `[PENDIENTE]` no pasa a plan.

**PARA.** Presenta la spec y espera aprobación. Si hay preguntas abiertas, hazlas: 3–5, concretas.

## 2. Plan: cómo, en pasos verificables

Crea `plan.md` junto a la spec, a partir de [templates/plan.md](templates/plan.md).

- Pasos de 15–60 minutos. Cada paso deja el proyecto compilando y con los tests en verde.
- En cada paso: ficheros, test que lo demuestra y comando de verificación.
- Orden habitual en el backend:
  1. Entidad y esquema (migración Flyway, ADR-0005; hasta el PR de build de P1, ver "Estado de implantación" en `AGENTS.md`).
  2. Dominio + tests unitarios.
  3. Servicio y eventos + test de integración del módulo.
  4. Controlador + test web.
  5. Instantánea OpenAPI.
- Orden habitual en el frontend:
  1. Tipos y cliente.
  2. Componente + test.
  3. Pantalla y navegación.
  4. Prueba manual en el móvil.

**PARA.** Espera la aprobación del plan.

## 3. Build: un paso cada vez

- Implementa **solo** el paso actual, con el cambio mínimo que cumple su criterio. Nada de refactors, renombrados ni "mejoras" que no estén en el plan.
- Respeta la propiedad de cada bloque (`AGENTS.md`) y las convenciones de la API (ADR-0008). Detalles en las skills `backend-module` y `frontend-feature`.
- Si descubres que el plan no funciona: **para**, explica por qué y propón un cambio del plan. No improvises otro camino.

## 4. Test: verificar antes de avanzar

- Escribe los tests del paso (skill `testing`), ejecútalos y avanza solo con todo en verde. Marca el paso como hecho en `plan.md`.
- Al terminar todos los pasos, ejecuta `./mvnw -B verify` (y `npm test` si hay frontend).

### Revisión final

Hazla en un contexto limpio si tu herramienta lo permite: en Claude, el subagente `spec-verifier`; en otras, una sesión nueva.

1. Cada criterio de aceptación tiene su test. Haz la tabla criterio → test.
2. Nada se ha cambiado fuera del alcance de la spec.
3. Ningún bloque usa el `Repository` o las entidades de otro.
4. Si cambió el contrato, `docs/api/openapi.json` está regenerado.
5. Si cambió la estructura, están actualizados `docs/architecture/workspace.dsl` y el ADR correspondiente (skill `adr`).

Para cerrar, cambia la spec a `estado: implementada` y resume:

- Qué ha cambiado.
- La evidencia: la salida real de los tests.
- Lo que queda pendiente.

## Atajos permitidos

- **Cambio trivial** (una línea, una errata, un renombrado local): sin spec ni plan, pero con test si cambia el comportamiento.
- **Bug:** test que lo reproduce (rojo), después el arreglo (verde), con `@Tag("regression")`. Basta con describirlo en el PR.
