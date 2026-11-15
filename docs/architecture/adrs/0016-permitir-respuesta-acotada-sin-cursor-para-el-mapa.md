---
status: proposed
date: 2026-11-15
---

# Permitir una respuesta acotada sin cursor para el mapa de incidencias

## Contexto

RF08 consulta una zona visible de Málaga, no un listado que deba recorrerse completo. Javier ha acordado con Juanjo una sola respuesta con puntos y aviso de truncado; Fernando permite la consulta mediante la fachada pública de P2. ADR-0008 establece cursor y máximo 100 para listados: esta decisión propone una excepción exclusiva de RF08.

## Opciones consideradas

1. Cursor convencional: compatible con listados, pero encadenar páginas puede descargar miles de marcadores de una zona que ya ha cambiado.
2. Truncado silencioso: pequeño, pero aparenta que el mapa representa todas las incidencias.
3. Selección relevante con límite y truncado explícitos, sin continuación automática.

## Decisión

Opción 3 para `GET /api/v1/search/map-incidents`, según spec `search/008`:

- `limit` entre 1 y 1000, por defecto 500; respuesta `{items, truncated}`, sin cursor ni COUNT.
- Área WGS84 obligatoria, máximo 0,5° por eje; validación 422 antes de consultar.
- Una proyección limitada a `limit + 1`; prioridad URGENT a LOW, nula al final, creación ASC e ID ASC.
- Si hay truncado, el consumidor pide acercar el mapa o filtrar; no encadena peticiones automáticamente.
- P2 conserva datos y consulta; `search` solo utiliza su fachada pública. Sin esquema nuevo, índices, caché ni PostGIS.
- RF07 y todos los demás listados mantienen ADR-0008 sin cambios. Este ADR no sustituye el ADR-0008 completo.

500/1000 y 0,5° son presupuestos iniciales de uso, no capacidad medida. Se revisarán al ejecutar capacidad con los SLO del equipo y al probar la pantalla, registrando latencia, errores, frecuencia de truncado y coste de representar los puntos. No se inventa un SLO antes de acordarlo con observabilidad.

## Consecuencias

- (+) Materialización y respuesta acotadas; el usuario sabe si faltan puntos.
- (+) Sin consultas por marcador ni conteo global.
- (−) El mapa truncado no muestra todos los resultados; hay que acercar o filtrar.
- (−) El límite no impide que PostgreSQL examine u ordene muchas filas; requiere medición posterior.

## Verificación

Tests de N=0/L-1/L/L+1, límite 1000, extensión máxima, prioridad/fecha/ID y consulta sin COUNT; OpenAPI publica `limit/truncated` y preserva RF07; ModularityTests comprueba fronteras.

## Revisión

Propuesta creada con la autorización de implementación de Juanjo. No se atribuye aprobación formal de este ADR a Javier o Fernando: queda pendiente de las dos revisiones exigidas por el repositorio antes de integrarlo. No cambia relaciones C4 ni añade tecnología.
