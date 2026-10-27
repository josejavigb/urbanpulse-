---
estado: implementada
modulo: urbancontext
rf: [RF22, RF24, RF26]
autor: juanjosolerg
fecha: 2026-10-27
---
# 009 · Contexto conectado y mapa de Málaga

Issue #78. El usuario aprueba la propuesta de integración y autoriza combinar #66
como dependencia en rama aislada, sin merges de PR ni cambios propios en código P1–P4.
Se aplica la delegación previa de decisiones rutinarias y revisión al final.

## Contrato

- GET /api/v1/incidents/{incidentId}/urban-context → 200 UrbanContextResponse.
- POST /api/v1/incidents/{incidentId}/urban-context:select-asset → 200 UrbanContextResponse;
  cuerpo {externalId: texto no vacío de máximo 200, source: UrbanSource obligatorio}.
- Ambas operaciones exigen OPERATOR por CurrentUserService de #66. 401 heredado de
  identidad; 403 FORBIDDEN propio de P5. Sin acceso a repositorios ajenos.
- 404 URBAN_CONTEXT_NOT_FOUND significa contexto todavía inexistente; no prueba que
  exista la incidencia. 422 VALIDATION_ERROR/INVALID_URBAN_ASSET, 400 MALFORMED_REQUEST,
  409 URBAN_CONTEXT_CONFLICT. Parámetro id positivo. Errores ProblemDetail existentes.

## Criterios de aceptación

1. Dado un operador, consulta y asociación llegan al servicio; otros roles reciben
   403 y sin token 401, sin consultar datos. Web tests de ambas rutas y errores.
2. Dado un contexto de PostgreSQL, HTTP devuelve su fotografía y persiste solo un
   candidato válido; el consumidor conserva calidad e idempotencia existentes.
3. Dado el contrato generado desde springdoc, los tipos del cliente se generan
   automáticamente y se verifica la instantánea P5. No se sustituye #39 general.
4. Dado un id y token suministrados por el contenedor de sesión, el panel consulta
   por HTTP y guarda la elección explícita; pendiente, fallos y conflictos permiten
   actualizar sin exponer mensajes internos. MSW verifica los flujos.
5. Dada la entrada propia P5, el mapa Leaflet parte de Málaga (36.7213,-4.4214),
   permite volver a Málaga y centra la incidencia al consultar. Sin datos no fabrica
   incidencias ni candidatos. Preview sintética separada, sin App.tsx ni navegación ajena.
6. Token solo en memoria, nunca URL, almacenamiento ni logs. La entrada aislada
   permite suministrar un token existente sin implementar login paralelo.
7. Backend completo, UI, lint, builds y navegador pasan antes de entrega.

## Arquitectura y dependencias

La dependencia de seguridad urbancontext → API raíz identity es una extensión
acotada de las dependencias iniciales ADR-0003, autorizada en la propuesta de
integración del usuario. Se documenta aquí sin editar ADR/AGENTS ajenos. Solo web
usa identidad; enriquecimiento asíncrono sigue usando exclusivamente eventos P2.
Para generar OpenAPI Boot4 exige springdoc 3.x según ADR-0008. Se actualiza solo
esa dependencia compartida, como requisito técnico del contrato aprobado, sin
implementar el test general de P1 #39. La instantánea y test P5 viven bajo urbancontext.
Las dependencias de test MSW y openapi-typescript están previstas por ADR-0012/0008.

## Límites

Fuentes municipales y teselas reales pendientes del acceso de red autorizado
anteriormente. No se certifica P5 completo con datos reales hasta comprobarlos.
Sin RF08, RF25, meteorología, geocodificación o modificaciones de otros bloques.

## Evidencia

- 18 pruebas nuevas de web, contrato e integración, incluidos login/JWT reales
  de P1 con perfil dev. Suite completa de integración: 570 pruebas sin fallos.
- 23 pruebas UI, lint y ambos builds; tipos regenerados desde la instantánea.
- Chromium escritorio y móvil de 360 px contra backend/PostgreSQL: consulta,
  dos marcadores, selección persistida, Ver Málaga, cero errores y sin overflow.
- Contrato null de selectedAsset expresado como anyOf (referencia o null) y
  comprobado antes de comparar la instantánea, para no perder nullabilidad.
- Capturas, instrucciones y límites en uso-local.md.
