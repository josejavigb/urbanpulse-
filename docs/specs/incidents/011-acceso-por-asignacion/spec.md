---
estado: borrador
modulo: incidents
rf: [RF02, RF06, RF11]
autor: Fernando Pinilla Molina
fecha: 2026-11-30
---

# 011 · Acceso del personal por asignación

[#192](https://github.com/josejavigb/urbanpulse-/issues/192) · V1-05 · D-22 · Amplía [incidents/008](../008-acceso-personal/spec.md).

## Objetivo

Aplicar el ámbito vigente del técnico en el servidor, incluso si abre directamente el detalle o la descarga de un archivo. La misma decisión debe poder aplicarse al mapa de [#181](https://github.com/josejavigb/urbanpulse-/pull/181) antes de contar o limitar los resultados.

## Alcance

P2 protege detalle, lectura y aportación de comentarios y adjuntos, y descarga. Acordar con P4 el contrato para aplicar el ámbito a consultas de personal. Las transiciones y los avisos son de P3. La integración de la ruta del mapa corresponde a Juanjo en #181.

## Criterios de aceptación

1. Dado un técnico con acceso y otro fuera del ámbito, cuando consultan la misma incidencia por URL, entonces el primero recibe el detalle y el segundo recibe la misma respuesta que para una incidencia inexistente.
2. Dado un reporte fuera del ámbito, cuando el técnico intenta listar, descargar o aportar evidencias y comentarios, entonces no obtiene contenido ni se crean registros o ficheros. La descarga responde igual que para un adjunto inexistente.
3. Dado un cambio de asignación ya confirmado, cuando ambos técnicos repiten las consultas con sus sesiones vigentes, entonces la decisión usa la nueva asignación. Cubrir pertenencia a varios departamentos, ninguno e incidencia sin asignación.
4. Dados un ciudadano propietario, otro ciudadano, un operador y un administrador, cuando leen o aportan, entonces se conserva la matriz de incidents/008, incluidos los 404 de privacidad y el 403 del administrador al aportar a una incidencia ajena.
5. Dada una consulta del mapa de #181, cuando P2 la ejecuta con el ámbito vigente, entonces devuelve hasta `limit` filas visibles que cumplen el área y los filtros. `truncated` solo es `true` cuando queda al menos una fila visible adicional. El plan detalla los casos del contrato de P2 y de la petición HTTP de P4.

## Contrato (ADR-0008)

| Operación existente | Resultado para el técnico fuera de ámbito (propuesta) |
|---|---|
| GET /api/v1/incidents/{id} | 404 INCIDENT_NOT_FOUND |
| GET y POST /api/v1/incidents/{id}/comments o /attachments | 404 INCIDENT_NOT_FOUND |
| GET /api/v1/attachments/{attachmentId}/content | 404 ATTACHMENT_NOT_FOUND |

Se conservan autenticación, DTO y permisos de escritura específicos de cada operación.

### Consulta pública para el mapa

- El servidor obtiene la identidad y los roles de la sesión autenticada. La consulta recibe el área (`bbox`), los filtros del mapa y el límite. Solo la autorización del servidor determina el ámbito del actor.
- La consulta acotada de P2 combina ámbito, `bbox` y filtros en la base de datos antes del orden y de `limit + 1`. P4 consume exclusivamente la fachada pública y el resultado acotado. `truncated` se calcula con las filas visibles de esa consulta.
- Para el permiso por ámbito técnico, la consulta solo puede devolver filas cuya visibilidad esté acreditada. La falta de pertenencias o asignaciones, o la imposibilidad de resolver el ámbito, jamás concede una consulta global. La respuesta concreta ante un fallo de resolución y la combinación de permisos de varios roles quedan por acordar.
- `IncidentService.findForMap(IncidentMapCriteria)` es el punto de extensión actual de #181. Queda por acordar si se mantiene esa firma o se expone una equivalente. La solución debe respetar ADR-0003.

## Eventos (ADR-0004)

La comprobación de permisos no publica un evento. Si el contrato entre módulos necesita una proyección mantenida por eventos, documentar su vigencia ante una reasignación antes de elegir esa solución.

## Datos (ADR-0005)

P1 es propietario de las pertenencias y P3 de las asignaciones. P2 conserva reportes y evidencias. Delimitar la fuente vigente sin acceder a tablas privadas ni introducir un ciclo P2 → P3 → P2.

## Impacto en otros módulos

[#235](https://github.com/josejavigb/urbanpulse-/issues/235) prevé exponer las pertenencias vigentes desde `identity`. [#225](https://github.com/josejavigb/urbanpulse-/issues/225) cubre el inicio del trabajo y los avisos por departamento. Fernando y José deben confirmar qué entrega de `lifecycle` expondrá la asignación vigente para las consultas de P2. Revisar con Javi y Juanjo los consumidores de listados y mapa. Mantener la privacidad por reporte de [DD-004](../../../design-docs/DD-004-incidencias-normalizadas.md) y [DD-005](../../../design-docs/DD-005-imagenes-en-servicio-externo.md).

Juanjo revisó en `f0b86ea` los requisitos que RF08 exige a la consulta y los seis escenarios de prueba del mapa. La matriz de permisos y la fachada concreta siguen pendientes del acuerdo entre P1, P2 y P3. [Revisión de RF08](https://github.com/josejavigb/urbanpulse-/pull/265#pullrequestreview-6112210930).

## Integración que se puede preparar ya

La PR [#280](https://github.com/josejavigb/urbanpulse-/pull/280) implementa la consulta de pertenencias de #235. Hasta que se integre, las pruebas de P2 pueden cubrir pertenencia múltiple, vacía y revocada con datos sintéticos. Para la asignación vigente de #225, P2 puede preparar casos de prueba de reasignación y pérdida de acceso sin importar código de P3. La fuente de producción sigue pendiente de acuerdo con José. Una llamada directa de P2 a P3 contradice la dirección permitida por ADR-0003 y AGENTS.md. Si se propone esa dependencia, hay que resolver el ciclo y aprobar un ADR antes de integrarla. Para una proyección por eventos, el acuerdo debe garantizar que una revocación confirmada ya surte efecto en la siguiente lectura.

El mapa de #181 ya está en `develop`. P4 podrá probarlo contra la decisión real de #192 cuando estén integradas ambas fuentes. D-22 permanece abierta hasta validar los permisos con datos reales.

## Supuestos

- [CONFIRMADO] La revisión de #181 requiere aplicar el ámbito antes de `limit + 1`. Un filtro del navegador no protege la petición directa.
- [PENDIENTE] Concretar si la pertenencia al departamento basta en todos los estados o si, al comenzar una intervención, también se exige la asignación personal. Acordar el tratamiento de un caso sin asignación y de roles combinados conforme a las reglas vigentes.
- [PENDIENTE] Acordar las fachadas públicas, la dirección de dependencias y qué entregas de #235 y #225 garantizan las pertenencias y la asignación vigentes. Concretar cuándo se reflejan una baja de departamento y una reasignación confirmada, incluso en sesiones abiertas.

## Preguntas abiertas

¿Qué filas puede leer y sobre cuáles puede aportar cada perfil antes y después de una reasignación? ¿Qué contrato permite decidirlo en detalle y en una consulta paginada? Registrar en esta spec la matriz y el acuerdo de P1, P2 y P3 antes de aprobar el plan de código.
