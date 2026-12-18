---
estado: verificacion de integracion
modulo: urbancontext
rf: [RF22, RF24, RF26]
autor: juanjosolerg
fecha: 2026-10-29
---
# 009 · Contexto conectado de Málaga: adaptación al develop actual

Issue #78. Continuación de la funcionalidad ya acordada en #90, cerrada sin
fusionar. El usuario autoriza decisiones rutinarias y revisión al final.
Esta rama parte de develop 7338e41 y se actualiza contra 38b45fc con #82/#85
ya integradas: no importa la antigua combinación de dependencias ni modifica
código de P1–P4. Se publica la PR tras verificar esta actualización.

## Contrato aprobado

### UUID del evento de selección · etapa 4

Ampliación acordada en [#360](https://github.com/josejavigb/urbanpulse-/pull/360#issuecomment-7740545746), sobre shared/005:
guardar en `urban_contexts.incident_uuid` el UUID recibido en `IncidentCreated`,
mediante una migración nueva y nullable. No consultar P2 ni reconstruir contextos
históricos. Los contextos anteriores conservan null; la auditoría usa
`withIncident(uuid)` solo cuando existe. No cambia el DTO HTTP ni sus permisos.

Criterios: UUID recibido conservado tras reenvíos; selección cambiada con UUID en
auditoría; legado sin UUID inventado; repetición sin segunda auditoría; rollback y
concurrencia conservan la auditoría única del ganador. Solo etapa 4: no se lleva
esta migración a las referencias congeladas de medición.

- GET /api/v1/incidents/{incidentId}/urban-context → 200 UrbanContextResponse.
- POST /api/v1/incidents/{incidentId}/urban-context:select-asset → 200 con selección
  confirmada. Cuerpo: externalId no vacío, máximo 200; source obligatorio.
- OPERATOR exigido al entrar en el servicio mediante requireAnyRole. Se reutilizan
  401 de identidad y ForbiddenException/403 comunes, sin 403 propio de P5.
- 404 URBAN_CONTEXT_NOT_FOUND: contexto inexistente o pendiente; no prueba la
  existencia de la incidencia. 400 MALFORMED_REQUEST, 422 VALIDATION_ERROR o
  INVALID_URBAN_ASSET, 409 URBAN_CONTEXT_CONFLICT (corrección real de #85).
- Id positivo, fechas UTC, distancias en metros, ProblemDetail existente.

## Criterios de aceptación

1. El servicio verifica el permiso común antes de acceder a datos. Sin token
   responde 401 y otros roles (incluido ADMIN sin OPERATOR) reciben 403.
2. HTTP consulta la fotografía y persiste solo candidatos válidos; una asociación
   distinta publica AuditableAction dentro de la transacción con actor y reloj.
   Una consulta o repetición sin cambios no genera otra auditoría. Se usa la API
   pública de auditoría para verificarla, sin repositorios de P1.
   La auditoría usa resourceType INCIDENT e id de incidencia, para compartir el
   filtro de historial. El actor se resuelve junto al permiso, antes de leer o guardar.
3. OpenApiContractTest verifica docs/api/openapi.json, regenerado desde código.
   Ninguna ruta/esquema previo de otros bloques cambia. El contrato expresa
   AssetSelection o null y usa bearerAuth común.
4. Los tipos P5 se generan desde ese contrato general. Una proyección temporal
   elimina únicamente rutas/tipos ajenos, sin guardar ni mantener otro snapshot.
   El generador openapi-typescript se ejecuta aislado, sin rebajar TypeScript 6.
5. El contenedor recibe id/token y consulta/selecciona mediante HTTP; pendiente,
   fallo, reintento, permisos, cambio de incidencia y conflicto se verifican con
   MSW. El cliente no calcula distancias ni asocia automáticamente.
6. Leaflet parte de Málaga (36.7213,-4.4214), centra la incidencia, permite volver
   a Málaga y conserva lista/coordenadas si faltan teselas. Vista a 360 px.
7. El token queda solo en memoria. Entrada funcional propia y preview sintética
   separadas; no se cambian App.tsx, navegación, login ni formularios ajenos.
8. Suites backend/UI, contrato, lint y builds pasan antes de preparar la entrega
   definitiva. Repetir sobre develop con #82/#85 integradas.

## Arquitectura y alcance

UrbanContextOperatorService separa las acciones HTTP con permisos del
UrbanContextService usado por el listener: enrich no exige una sesión.
Solo consume la API raíz de identity y AuditableAction de shared, según las
convenciones vigentes. Auditoría dentro de la transacción, después del cambio.
Sin migraciones, dependencias backend ni seguridad paralela.

El CI general conserva backend/lint/build principal. El workflow UI P5 ejecuta
sus pruebas, regeneración de tipos y build aislado; no duplica el CI backend.

## Pendientes y límites

#82 aporta el registro durable y #85 la traducción del conflicto real, ambos
integrados en develop. Esta rama no los reimplementa. El test web usa la excepción
real y una regresión de integración verifica concurrencia, auditoría y rollback
desde el servicio protegido. Datos municipales y teselas descargadas siguen pendientes
de acceso; las fixtures son sintéticas. Montaje final en sesión/navegación a
coordinar con sus responsables. Sin RF08, RF25, geocodificación o meteorología.
