# Specs de funcionalidades

Una carpeta por funcionalidad, agrupadas por módulo:

```
docs/specs/
├── identity/
├── incidents/
│   └── 001-registrar-incidencia/
│       ├── spec.md   ← qué y por qué: criterios de aceptación, contrato, eventos, datos
│       └── plan.md   ← cómo: pasos pequeños con su test y su comando de verificación
├── lifecycle/
├── search/
├── urbancontext/
├── shared/        ← transversal: configuración común y shared (P1), p. ej. la observabilidad
└── frontend/
```

- Las plantillas y el procedimiento están en `.agents/skills/feature-workflow/`.
- Numeración: `NNN` correlativo **dentro de cada módulo**.
- Estados (cabecera de `spec.md`): `borrador`, `aprobada` (la revisa una persona del equipo) e `implementada`.
- Una spec aprobada que cambia mucho se reabre (vuelve a `borrador`) y se revisa otra vez. No se reescribe en silencio.
