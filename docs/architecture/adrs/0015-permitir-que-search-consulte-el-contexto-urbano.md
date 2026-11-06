---
status: accepted
date: 2026-11-02
---

# Permitir que `search` consulte el contexto urbano para filtrar por distrito

## Contexto

RF07 exige filtrar la bandeja del personal por distrito. El distrito de una incidencia se calcula y persiste como parte del contexto de P5 (`urbancontext`), de forma asíncrona. ADR-0003 no permite actualmente que P4 (`search`) consulte P5.

El filtro de estado, categoría, fecha y prioridad puede resolverse mediante P2, que es dueño de la incidencia. El filtro por departamento ya tiene una propuesta específica en ADR-0014, limitada a `AssignmentService.incidentIdsAssignedTo`. Este ADR solo propone resolver la nueva dependencia necesaria para el filtro por distrito.

No hay un umbral de rendimiento acordado para RF07. La v1 debe mantener la búsqueda paginada y evitar duplicar datos entre módulos. Devolver a P4 la lista completa de IDs de incidencias de un distrito podría crecer con los datos y repetiría el riesgo registrado en D-L8 para asignaciones.

## Opciones consideradas

1. Permitir que `search` use dos métodos públicos de `UrbanContextService`: listar el catálogo pequeño de distritos y filtrar por distrito un lote acotado de IDs candidatos de P2.
2. Duplicar distrito en `search` o `incidents`. Rompe la propiedad de datos y exige mantener dos copias coherentes.
3. Devolver a P4 todos los IDs de incidencias de un distrito. Es sencillo, pero crea una lista potencialmente grande en memoria y una consulta `IN` cuyo coste crece con el distrito.
4. Proyectar los eventos de P5 en una tabla de `search`. Añade persistencia, listeners y consistencia eventual para un único filtro.
5. Omitir el filtro de distrito. RF07 quedaría incompleto.

## Decisión

Opción 1.

- P4 puede llamar a `urbancontext.UrbanContextService`, en su paquete raíz, exclusivamente para:
  - listar opciones de distrito (`externalId`, nombre);
  - filtrar un lote de IDs de incidencia candidato por distrito, devolviendo solo los IDs del lote cuyo contexto calculado contiene el distrito.
- El lote de IDs procede de una página de candidatos ordenada y filtrada por P2, con un máximo de `pageSize + 1` (101) elementos. P5 nunca devuelve todos los IDs de un distrito.
- No se exponen entidades, repositorios ni subpaquetes de P5.
- El filtro se basa en el contexto persistido. Una incidencia sin contexto calculado todavía no coincide; no se bloquea la petición esperando al enriquecimiento.
- P4 conserva el orden de los candidatos y avanza el cursor sobre las filas examinadas por P2. La página puede quedar parcial o vacía y mantener un token de continuación cuando P5 descarte candidatos; el cliente debe permitir avanzar. Los tests verifican que ese cursor no repite ni omite coincidencias.
- No se añade una dependencia de P5 hacia P4 ni se cambia la propiedad de los datos. Se actualizan `AGENTS.md` y el modelo C4.

## Consecuencias

- (+) El distrito sigue teniendo un único dueño y no se mantiene una proyección duplicada.
- (+) El lote acotado impide materializar en P4 todos los IDs del distrito y mantiene el contexto bajo su dueño.
- (+) El filtro no espera al procesamiento asíncrono y mantiene su comportamiento explícito ante contexto pendiente.
- (−) P4 depende de la API pública de P5 y una página puede traer menos resultados o quedar vacía con continuación.
- (−) Las llamadas a P5 crecen con las páginas examinadas; se revisará si las mediciones de la bandeja muestran que la latencia incumple un objetivo que acuerde el equipo.

## Verificación

- `ModularityTests` verifica la frontera de módulos y la ausencia de ciclos.
- Tests de `UrbanContextService` verifican el catálogo, la coincidencia exacta y que solo filtra IDs incluidos en el lote acotado.
- Tests de búsqueda verifican páginas parciales/vacías con continuación, ausencia de omisiones o duplicados y exclusión de incidencias sin contexto.
- El modelo C4 muestra la relación P4 → P5 dentro del alcance implementado de la v1.
