---
estado: borrador
modulo: urbancontext
rf: [RF04, RF26]
autor: Juanjo
fecha: 2026-12-09
---

# 011 · Dirección normalizada desde el callejero municipal

Issue #335 · F4/DD-002 · Relacionada con #243 y la aclaración de alcance #337. Esta propuesta documental está autorizada por Juanjo; no es una implementación ni da por aprobados los contratos compartidos.

## Objetivo

Completar RF04 con una dirección obtenida de datos municipales de Málaga y su distancia al punto reportado. Preservar el alta independiente del proveedor y distinguir una coincidencia aproximada de una dirección postal exacta. La dirección no se solicita a un geocodificador externo ni se inventa si no hay evidencia suficiente.

## Alcance

- Dentro de F4: importar una capa municipal verificada de portales o vías/tramos, resolver contra una copia local y conservar fuente, identificador, distancia y vigencia. Actualizar el detalle y el histórico mediante los contratos públicos que se acuerden.
- Resolver para el punto y fecha del reporte, sin cambiar sus coordenadas originales. Las uniones de reportes no autorizan sobrescribir las direcciones originales.
- Incluir las incidencias anteriores mediante el relleno de V1-15, con marca explícita de resolución retrospectiva cuando proceda.
- Fuera: Nominatim/Google u otro geocodificador externo, red en la petición de alta/detalle, escritura de P5 en entidades/repositorios de incidents, índices/PostGIS/caché anticipados y código antes de resolver dependencias y aprobar spec/plan.

## Criterios de aceptación propuestos

1. Dada una incidencia con coordenadas válidas y una copia municipal utilizable, el enriquecimiento produce la dirección sustentada por el registro seleccionado y la distancia en metros; su detalle la presenta solo a quien tenga acceso. Número solo si la fuente lo aporta; si solo hay vía/tramo, se identifica como tal.
2. Sin candidato dentro del umbral acordado, se conserva ausencia explícita, sin fabricar nombre/número ni usar un centro de distrito como dirección. El umbral y su justificación siguen abiertos (Q-2).
3. Caída del callejero o del servicio: el alta sigue devolviendo 201 y no espera al proveedor; se conserva contexto pendiente/degradado según el contrato de F4 y se puede completar tras la recuperación sin duplicar la foto ni alterar el punto original.
4. Dos candidatos a igual distancia se resuelven según una regla explícita, determinista y revisada; no se atribuye precisión postal a una elección arbitraria (Q-2).
5. Se conserva fuente/identificador, versión o fecha de ingesta conocida, distancia y calidad de la resolución. Una fecha municipal de observación ausente no se sustituye por la fecha de descarga.
6. La dirección llega a incidents/detalle mediante una API/evento público aprobado con Fernando. Repetir la misma resolución es idempotente y no permite modificar el reporte equivocado ni perder fotos previas al unir reportes (Q-3).
7. El relleno de incidencias anteriores usa paginación y lotes públicos acotados, sin acceso a tablas ajenas. Distingue enriquecimiento retrospectivo de una observación histórica y se puede reanudar (Q-4).
8. La verificación manual con datos municipales reales registra URL, formato/CRS, campos, licencia/fechas disponibles, caso positivo y sin candidato; no se presenta una fixture sintética como dato del portal.
9. D-05 se cierra con la implementación y la revisión de Fernando, no por publicar este borrador. N1 de DD-002 distingue normalización local municipal de un geocodificador externo.

## Contrato y preguntas abiertas

No se añade todavía un endpoint, campo de evento ni escritura en Incident. `normalizedAddress` pertenece a incidents; su existencia no autoriza a P5 a rellenarlo directamente.

- **Q-1 · Fuente (Juanjo, con evidencia municipal):** capa de portales o de vías/tramos, URL real, campos de identificador/nombre/número, geometrías, CRS, cobertura, licencia y fecha. No están verificados aquí; no se propone una URL ni campos supuestos. La comprobación de barrios/paradas anterior no valida esta capa nueva.
- **Q-2 · Resolución/precisión (Juanjo/equipo, geometría con Nacho):** Nacho confirma en #339 que, para tramos, basta punto–segmento con proyección local en `shared.geo` (ADR-0006), sin librería nueva. La geometría real, umbral, desempate y representación de vía/tramo frente a portal siguen abiertos hasta Q-1. Haversine entre puntos no acredita distancia a una línea; no se decide un nuevo empaquetado geográfico.
- **Q-3 · Entrega y privacidad (Fernando/Juanjo, con DD-001/DD-004):** dirección en la foto de contexto, proyección en `normalizedAddress`, o ambas; identidad de reporte/foto y semántica de actualización, permisos, versionado/idempotencia y exposición de distancia/procedencia. Debe permitir la lectura de RF04 sin que P5 escriba en repositorios de P2. El cambio público requiere revisión de Fernando.
- **Q-4 · Relleno y copia local (Fernando/Nacho/Juanjo):** fachada paginada, estado/reanudación, foto retrospectiva y relación con Q-2/Q-5 de DD-002. No basta reutilizar un listado sin confirmar que aporta coordenadas, instante e identidad necesarios.
- **Q-5 · Refresco (Juanjo/Nacho):** confirmado por Nacho: manual o diario, como los catálogos actuales. Nunca una descarga por incidencia. La política de caducidad ante fallos se concretará con la fuente real.
- **Q-6 · Consumidores (Javier/Juanjo), acordada en #339:** el mapa muestra solo `normalizedAddress` tal como llega de incidents, nulo si falta, en la tarjeta del punto. El técnico lo verá solo en su ámbito cuando estén integradas ambas partes de #346/#192. La bandeja no muestra dirección. Distancia y procedencia permanecen en el contexto, solo OPERATOR; no se añaden a search. No hace falta cambiar RF08 ni search si incidents recibe la dirección por la API pública acordada con Fernando. Añadir procedencia al mapa exigiría otra spec y permiso.

## Orden de trabajo cuando se desbloquee

1. Validar la capa y resolver Q-1/Q-2 con muestras oficiales, sin importar aún en producción.
2. Acordar Q-3/Q-4/Q-6 con Fernando, Nacho y Javier; cerrar ADR compartidos necesarios de F4 y la revisión parcial de ADR-0015.
3. Aprobar esta spec y su plan, declarando cada cambio de módulo/contrato y las verificaciones.
4. Implementar por pasos con tests y API pública, fixture saneada y prueba de recuperación/retrospectiva.
5. Validar la fuente real, actualizar D-05 y cerrar #335 solo tras integración y revisión.

## Acuerdos y propuestas recibidas (2026-12-11)

Actualización 2026-12-12: Fernando aprueba esta entrega **como spec en borrador**, no para implementar. Redactará ADR-0030 tras ADR-0029/#197, cuando Q-1 esté validada. Javier confirma Q-6; su aprobación global espera Q-1 a Q-4. Se conserva estado borrador y no se cierra D-05.

- #337 ya integrada confirma RF04 dentro de F4; no aprueba los contratos de esta spec.
- Nacho propone incluir la dirección en la foto de contexto de F4 y revisar su escritura. Esa foto sigue pendiente de DD-001: no se da por aprobada su identidad ni su proyección.
- Fernando confirma que el grafo vigente no permite escritura directa de P5 ni que incidents escuche urbancontext (ciclo). Propone **un ADR nuevo y estrecho**, todavía no aprobado, para `IncidentService.recordNormalizedAddress(incidentId, address, source, distanceMeters)`: idempotente para la misma dirección, solo `normalizedAddress`, sin tocar reportes/fotos ni exigir rol de usuario al listener. La dirección del detalle usaría los permisos de incidents, sin ampliar RF24 ni RF08.
- Para Q-4, Fernando propone usar las coordenadas ya conservadas desde `IncidentCreated` en urbancontext, con lotes y progreso reanudable; no hace falta una nueva fachada de lectura de incidents. Debe verificarse la cobertura histórica real y registrar ausencias, sin inventar coordenadas.
- #197/ADR-0029 puede trasladar la dirección al reporte. Debe quedar explícito en el futuro ADR y coordinarse antes de fijar la identidad de la escritura. D-05 la cerrará Fernando tras integrar la implementación.
- La propuesta de Fernando y la de la foto no se fusionan unilateralmente: falta acordar cuál es fuente de verdad, identidad de reporte/foto, procedencia e idempotencia. El [plan condicionado](plan.md) separa preparación autorizada de implementación bloqueada.

### Verificación externa

El 2026-12-11 se reintentó acceso HTTPS a `datosabiertos.malaga.eu`: el proxy rechazó CONNECT con HTTP 403, antes del TLS del servidor. No prueba ausencia de la capa ni un problema de certificado FNMT. Q-1 sigue pendiente: no se ha verificado URL, campos ni portales con número. No se sustituye por datos inventados ni un geocodificador externo.

El 2026-12-12 se repitió la comprobación y se intentó descubrimiento legítimo por el catálogo estatal `datos.gob.es`, la web municipal `www.malaga.eu`, SIG municipal y referencias públicas de código. Los portales responden CONNECT 403 del proxy; no se encontró una copia de callejero/portales con procedencia oficial verificable en esas referencias. El código de la extensión CKAN municipal no acredita ni el dataset ni sus campos.

Vía para cerrar Q-1 sin eludir restricciones: desde una conexión permitida, descargar la capa publicada y su ficha/metadatos; aportar archivo original, URL de ficha y recurso, fecha, licencia y SHA-256. Juanjo comprobará geometrías/CRS, identificador, nombre y número realmente presentes, cobertura y ejemplos positivos/sin candidato. Una captura o descripción verbal no sustituye el archivo; no se valida la fuente por el nombre `.geojson`. No se requieren cambios del contrato para analizar esa evidencia. Hasta disponer de ella, Fernando no puede fijar ADR-0030 con datos reales.

## Pruebas necesarias (todavía no ejecutadas)

- Unitarias: cálculo para la geometría elegida, borde de umbral, empate, dato inválido/CRS no admitido, ausencia y procedencia sin fechas inventadas.
- Parser/contrato con fixtures oficiales saneadas: campos ausentes, variantes geométricas y respuesta inválida, conservando la última copia utilizable.
- Integración con PostgreSQL 16/Testcontainers: importación atómica, resolución, idempotencia, recuperación tras fallo y relleno paginado reanudable.
- Contrato de módulo/evento y HTTP: permisos del detalle, casos permitido/denegado, alta no bloqueada y OpenAPI regenerado si cambia. Mantener ModularityTests.
- Regresión: dos reportes unidos con puntos/horas distintos conservan sus direcciones/fotos y la referencia común acordada. No seleccionar una dirección por UUID operativo sin ese acuerdo.
- Manual: muestras reales del portal, dentro/fuera de cobertura, precisión representada de forma honesta y revisión de Fernando sobre D-05.

## Dependencias y estado

### ADR-0029 / modelo de reportes · revisión 2026-12-13

#352 propone, con revisión favorable de Juanjo, que `normalizedAddress` sea del **reporte**, identificado por su id local inmutable, y que la incidencia operativa muestre la dirección de su reporte de referencia. El UUID operativo no es un id de reporte; no se añade un UUID de reporte ni se cambia RF08 por esta nota. ADR-0029 continúa propuesto y necesita dos aprobaciones; #353 continúa borrador. No son contratos integrados.

Esto concreta la propiedad de Q-3 para la futura revisión de ADR-0030: escribir por `reportId`, usando el punto/fecha originales; nunca traducirlo a la superviviente y reescribir las direcciones de los demás. El método `recordNormalizedAddress(incidentId, ...)` mencionado arriba queda como propuesta histórica del 11 de diciembre, **no una firma aprobada**: Fernando redactará el contrato correcto después de ADR-0029 y de validar Q-1.

El contexto sigue siendo **operativo** según la propuesta P2. Conservar sus fotografías/selecciones históricas no significa identificarlo por el reporte ni elegir automáticamente la foto de la superviviente. DD-002 sigue pendiente de acordar referencia activa, separación, correlación/recibos y eventos. No se recalculan fotos ni se inventa una fecha de observación al unir/separar.

El alias `idOf(uuid de absorbida) → superviviente` propuesto por ADR-0029 no identifica el origen de una foto histórica ni el reporte al que escribir dirección. No usarlo para colapsar F-A/F-B en backfill; hace falta el contrato público de identidad original acordado con P2, sin repositorios ajenos ni una nueva firma decidida aquí.

Q-6 de esta spec permanece confirmada: search solo muestra la dirección de referencia que entrega incidents; distancia/procedencia siguen en contexto OPERATOR. El ciudadano no gana acceso al contexto operativo ni a ubicaciones/evidencias de otro reporte. La transición del detalle se hará con el contrato aprobado de P2, no modificando sus repositorios.

Q-1 municipal sigue sin evidencia nueva (CONNECT 403 al portal el 2026-12-13). La revisión de ADR-0029 no valida una fuente ni cierra precisión/umbral, spec/plan de implementación o D-05. Antes de código: fuente real, aceptación de ADR-0029, ADR-0030 y contratos de F4 pendientes.

#337 aclara el reparto de RF04 para la entrega final; no añade el contrato ni el parser. #243 sigue condicionado a las decisiones de F4. #324 ya está integrada, pero ADR-0017 sigue proposed y las preguntas compartidas de DD-002 no quedan resueltas por esa aceptación. Este borrador no cierra ninguna de ellas ni autoriza implementar el servicio.

No se ha descargado/verificado la nueva capa, elegido umbral, añadido código, dependencia, esquema, migración ni optimización. Tampoco se cambia un ADR aceptado. El plan condicionado no autoriza comenzar código hasta aprobar esta spec, el plan y los contratos/ADR pendientes.
