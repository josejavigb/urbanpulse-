---
estado: borrador        # borrador | aprobada | implementada
modulo: incidents       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF03]
autor:
fecha: AAAA-MM-DD
---

# NNN · Título corto de la funcionalidad

## Objetivo

Una o dos frases: qué problema resuelve y para quién.

## Alcance

- Incluye: …
- Fuera de alcance: …

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado …, cuando …, entonces …
2. Dado …, cuando …, entonces …

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| POST | `/api/v1/incidents` | CITIZEN | `CreateIncidentRequest` | 201 `IncidentResponse` + `Location` | 422 `VALIDATION_ERROR` |

```java
record CreateIncidentRequest(String title, String description, Double latitude, Double longitude, Double accuracyMeters, Long categoryId) {}
record IncidentResponse(Long id, String title, String status, Instant createdAt) {}
```

## Eventos (ADR-0004)

- Publica: …
- Consume: …

## Datos (ADR-0005)

Tablas o columnas nuevas o modificadas. Saldrán en una migración Flyway nueva (`V<yyyyMMddHHmm>__<modulo>_<desc>.sql`).

## Impacto en otros módulos

Ninguno, o bien: qué necesita cada módulo afectado y quién lo revisa.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[INFERIDO]` …

## Preguntas abiertas

- …
