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
5. Dados más puntos ajenos que el límite y un punto permitido, cuando P4 consume el ámbito en #181, entonces obtiene el permitido y calcula `truncated` solo con filas visibles. Probar además el caso con más filas visibles que el límite. P2 prueba el contrato productor, Juanjo la petición HTTP al mapa.

## Contrato (ADR-0008)

| Operación existente | Resultado para el técnico fuera de ámbito (propuesta) |
|---|---|
| GET /api/v1/incidents/{id} | 404 INCIDENT_NOT_FOUND |
| GET y POST /api/v1/incidents/{id}/comments o /attachments | 404 INCIDENT_NOT_FOUND |
| GET /api/v1/attachments/{attachmentId}/content | 404 ATTACHMENT_NOT_FOUND |

Se conservan autenticación, DTO y permisos de escritura específicos de cada operación. Documentar con P4 cómo se expresa el ámbito en una consulta sin cargar previamente todas las incidencias. El identificador del actor procede de la sesión.

## Eventos (ADR-0004)

La comprobación de permisos no publica un evento. Si el contrato entre módulos necesita una proyección mantenida por eventos, documentar su vigencia ante una reasignación antes de elegir esa solución.

## Datos (ADR-0005)

P1 es propietario de las pertenencias y P3 de las asignaciones. P2 conserva reportes y evidencias. Delimitar la fuente vigente sin acceder a tablas privadas ni introducir un ciclo P2 → P3 → P2.

## Impacto en otros módulos

Nacho aporta la pertenencia en [#235](https://github.com/josejavigb/urbanpulse-/issues/235), José el contrato de asignación en [#225](https://github.com/josejavigb/urbanpulse-/issues/225). Revisar con Javi y Juanjo los consumidores de listados y mapa. Mantener la privacidad por reporte de [DD-004](../../../design-docs/DD-004-incidencias-normalizadas.md) y [DD-005](../../../design-docs/DD-005-imagenes-en-servicio-externo.md).

## Supuestos

- [CONFIRMADO] La revisión de #181 requiere aplicar el ámbito antes de `limit + 1`. Un filtro del navegador no protege la petición directa.
- [PENDIENTE] Concretar si la pertenencia al departamento basta en todos los estados o si, al comenzar una intervención, también se exige la asignación personal. Acordar el tratamiento de un caso sin asignación y de roles combinados conforme a las reglas vigentes.
- [PENDIENTE] Identificar las fachadas públicas y la dirección de dependencias que usarán detalle y consultas.

## Preguntas abiertas

¿Qué filas puede leer y sobre cuáles puede aportar cada perfil antes y después de una reasignación? ¿Qué contrato permite decidirlo en detalle y en una consulta paginada? Registrar en esta spec la matriz y el acuerdo de P1, P2 y P3 antes de aprobar el plan de código.
