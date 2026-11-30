---
estado: borrador
modulo: incidents
rf: [RF06]
autor: Fernando Pinilla Molina
fecha: 2026-11-30
---

# 012 · Filtrar y ordenar los reportes propios

[#193](https://github.com/josejavigb/urbanpulse-/issues/193) · V1-08 · Amplía [incidents/004](../004-consulta-mis-incidencias/spec.md).

## Objetivo

Permitir que un ciudadano encuentre un reporte propio aunque la coincidencia esté en una página posterior. El propietario, los filtros y el orden se aplican en la consulta antes de paginar.

## Alcance

Ampliar el listado ciudadano existente y conservar su contrato por defecto. La pantalla se desarrolla en [frontend/013](../../frontend/013-filtros-de-mis-incidencias/spec.md). El filtro por día del buzón de avisos tiene otra issue, #256.

## Criterios de aceptación

1. Dado un cliente anterior, cuando pide `reporter=me` sin filtros ni orden, entonces conserva DTO, tamaño por defecto 20, máximo 100 y orden por creación e ID descendentes. Un cursor anterior sigue sirviendo para la consulta por defecto.
2. Dados reportes de dos propietarios, cuando el primero combina estado y categoría, entonces recibe todas y solo sus coincidencias, incluidas las que estaban después de la primera página sin filtros. La combinación sin coincidencias devuelve lista vacía y cursor nulo.
3. Dados tres reportes con la misma fecha, cuando se recorre el resultado con tamaño 1 en cada sentido, entonces cada ID aparece una vez y el ID desempata en el mismo sentido que la fecha. Al finalizar desaparece el cursor.
4. Dado un cursor de una consulta filtrada, cuando cambian los filtros o el sentido del orden, entonces la nueva búsqueda comienza sin cursor. Si un cliente reenvía un cursor incompatible, la API devuelve el error de cursor. La identidad se comprueba en cada petición.
5. Dado un estado, categoría, orden o cursor inválido, cuando se solicita la página, entonces se conserva el formato ProblemDetail de ADR-0008. Cubrir el valor fuera del dominio por separado de un token mal formado.

## Contrato (ADR-0008)

| Método y ruta | Parámetros | Resultado |
|---|---|---|
| GET /api/v1/incidents | `reporter=me`, `pageSize`, `pageToken`; propuesta opcional `status`, `categoryId` (>0), `sort=createdAtDesc\|createdAtAsc` | 200 con `items` de tipo IncidentSummary y `nextPageToken` |
| Errores | 401 sin sesión, 400 INVALID_PAGE_TOKEN para token inválido o incompatible, validación de filtros conforme al contrato vigente | ProblemDetail |

Los filtros se combinan con AND. Una categoría válida sin coincidencias devuelve 200 con lista vacía. El orden ascendente invierte también el desempate y el predicado del cursor. Los clientes conservan los parámetros al pedir la página siguiente.

## Eventos (ADR-0004)

Consulta de solo lectura. No publica ni consume eventos.

## Datos (ADR-0005)

Reutilizar el índice existente sobre propietario, fecha de creación e ID. Filtrar por el propietario autenticado también en páginas posteriores y pedir como máximo tamaño + 1. Evaluar índices adicionales con evidencia en #195.

## Impacto en otros módulos

Frontend consume la ampliación mediante [frontend/013](../../frontend/013-filtros-de-mis-incidencias/spec.md). Conservar los cursores de historial, comentarios y otros consumidores de shared. [DD-004](../../../design-docs/DD-004-incidencias-normalizadas.md) mantiene una fila por reporte ciudadano al normalizar incidencias.

## Supuestos

- [CONFIRMADO] La issue requiere filtros y orden sobre todos los reportes propios, paginación sin pérdidas y prueba con dos propietarios.
- [INFERIDO] Para la primera entrega proponemos estado, categoría y fecha de creación en ambos sentidos. Estos controles y los nombres de parámetros son una propuesta para revisar con Fernando y con el diseño de #201.
- [INFERIDO] Los cursores de nuevas consultas se vinculan a sus criterios normalizados. El formato histórico solo se acepta en la consulta por defecto.

## Preguntas abiertas

Al revisar el borrador, contrastar estos controles con el diseño de «Mis reportes» enlazado en #193. Registrar cualquier ajuste antes de aprobar contrato y plan.
