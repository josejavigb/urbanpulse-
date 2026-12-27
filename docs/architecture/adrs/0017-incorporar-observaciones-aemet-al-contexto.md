---
status: proposed
date: 2026-12-02
---

# Incorporar observaciones AEMET al contexto conservando su procedencia temporal

## Contexto

[DD-002](../../design-docs/DD-002-servicio-datos-externos.md) propone incorporar meteorología AEMET al contexto de las incidencias de Málaga (RF23), sin bloquear el alta (RF26). Una predicción, una observación pasada y el tiempo consultado hoy no significan lo mismo. La ausencia de información tampoco significa precipitación o temperatura cero.

Este ADR desarrolla esa elección de fuente y semántica. Sigue **proposed**: no implementa ni sustituye ADR vigentes. La extracción del servicio, su BD en contenedor propio, UUID y comunicación durable pertenecen a los ADR comunes coordinados en [#233](https://github.com/josejavigb/urbanpulse-/issues/233) y la validación registrada en [#272](https://github.com/josejavigb/urbanpulse-/pull/272). Los detalles de ingesta se concretan en urbancontext/013; la base 012 ya está integrada. La integración durable de fotos sigue en 014.

Objetivos verificables: cero llamadas al proveedor en la petición de alta; cero observaciones futuras presentadas como contexto pasado; ausencia y procedencia preservadas al leer o repetir una resolución. No se afirma un SLO de producción ni cobertura meteorológica medida.

## Opciones consideradas

1. **Observaciones de estaciones AEMET elegibles para el lugar e instante del reporte.** Tienen procedencia temporal comprobable; cobertura, retraso y representatividad limitados.
2. **Predicción AEMET por municipio.** Describe lo previsto para un periodo y puede servir para otras funciones, pero no acredita lo observado cuando se reportó.
3. **Consultar el último dato disponible al abrir el detalle.** Simplifica el almacenamiento histórico, pero cambia el contexto con cada consulta y vincula la lectura al proveedor.

## Decisión

Proponer la opción 1, con estas reglas:

- Refrescar un conjunto configurable de estaciones verificadas en segundo plano. Resolver sobre datos ya importados, sin una descarga por incidencia ni al abrir el detalle.
- Elegir la estación más cercana entre las que tengan observación válida para el punto e instante originales, con límites iniciales configurables de 6 horas y 25000 metros, inclusivos, respecto al punto/instante originales. Reutilizar la geometría compartida; el empaquetado se revisa en 013.
- Validar instante/zona horaria, unidades e intervalo de cada variable con metadatos oficiales. Un dato o agregado posterior al reporte no se presenta como observación anterior. No inferir causalidad en el punto de la incidencia.
- Guardar en la foto los valores utilizados, fuente/estación, instante o intervalo observado, distancia, unidades y versión; distinguir observación de descarga/vigencia. Si no hay observación elegible, conservar su ausencia y motivo, sin sustituirla por cero o tiempo actual.
- Una caída de AEMET no elimina territorio/activos válidos ni bloquea el alta. Conservar el último dato válido solo cuando siga siendo elegible; fuera de sus límites, declarar ausencia. El detalle lee la foto local y no reescribe sus valores al refrescar las fuentes.
- Mantener la respuesta estable al repetir la misma resolución según el contrato durable común. La identidad de fotos sigue el id original del reporte según Fernando en #243: unir no las reescribe y separar conserva una referencia resoluble aunque la foto llegue después. Una foto inexistente sigue ausente. Actualizar fotos degradadas se aplaza (D-UC6), sin sobrescribirlas.
- API key solo en entorno; TLS verificado, destinos restringidos y sin claves ni coordenadas en logs. No añadir autenticación, librerías ni recolectores propios en este ADR.

## Parámetros iniciales propuestos para aprobación

Fernando delegó su elección configurable en #243 el 27/12/2026. Esto concreta
la propuesta; **status continúa proposed** hasta aceptación humana. No confundir
esa delegación con aprobación de la spec/plan de implementación.

- **Edad máxima 6 h**, calculada entre observedAt y reportedAt original,
  nunca respecto a la hora en que se abre el detalle. Las observaciones de la
  muestra son horarias y el último dato tenía 3 h 08 min al descargarlo; eso
  evidencia retraso posible, no una cadencia garantizada. Se tolera información
  de varias horas con procedencia visible, margen de un refresco horario y
  recuperación de una consulta fallida; no se presenta como tiempo actual.
  Más de 6 h o cualquier instante futuro implica ausencia. Es un compromiso
  operativo revisable, no un límite meteorológico validado científicamente.
- **Distancia máxima 25 km**, utilizando Haversine compartido. Limita la
  extrapolación regional de una estación verificada cercana (6175X, Rincón),
  sin afirmar cobertura de Málaga entera ni condiciones exactas en una calle.
  Elegir la más próxima entre estaciones con datos elegibles, mostrando
  estación/distancia. No usar la más próxima sin observación válida.
- **Refresco cada 1 h** para datos de resolución horaria; sin peticiones por
  incidencia. Municipales cada 24 h, copia elegible durante 48 h desde ingesta,
  sin inventar observedAt municipal (D-UC4). Estas cifras municipales son
  política local, no frecuencia de actualización prometida por el Ayuntamiento.
- **Retención normalizada 7 días**, suficiente para resoluciones demoradas y
  diagnóstico reciente con volumen acotado. No es archivo meteorológico anual
  ni autorización de backfill. Las fotos y recibos conservan valores/huellas
  empleados independientemente de esa purga; no se recalculan por refresco.
- **Presupuesto local global por clave: 6 llamadas HTTP/h**, incluyendo
  operación, datos, metadatos, reintentos y reacquisición por URL caducada.
  Con una estación y éxito normal son 3/h (72/día); el techo local es 144/día,
  no una cuota concedida por AEMET. Un único ciclo horario, hasta un retry
  transitorio adicional y presupuesto persistido evitan multiplicación por
  arranque, concurrencia o número de incidencias. Ampliar estaciones comparte
  el mismo tope. Antes de activar la clave se debe comprobar la cuota aplicable.
- **Conexión 2 s / lectura 5 s**, cuerpos datos 2 MiB / metadatos 256 KiB,
  destinos HTTPS permitidos y clave únicamente en la operación autenticada.
  Respetar Retry-After de 429 con pausa persistida; sin él, pausa mínima 1 h.
  No provocar un 429 real para probarlo. Un fallo preserva la copia únicamente
  mientras siga siendo elegible; nunca prolonga su edad artificialmente.

Configuración y fronteras exactas en [spec 013](../../specs/urbancontext/013-fuentes-y-refresco/spec.md).
La muestra es evidencia de campos, unidades, atribución y antigüedad observada;
no acredita cuota pública, plazo de URLs ni disponibilidad. Los 404 de operación
no se confunden con HTTP del sobre ni con URL temporal caducada.

## Fuentes y limitación de comprobación

- [Datos y metadatos oficiales recibidos](../../specs/urbancontext/013-fuentes-y-refresco/samples/README.md), con hashes, operación por estación y descarga confirmada 17:08 UTC del 26/12. Metadatos: fint UTC, ta °C, hr %, prec mm/hora anterior y campos opcionales; autoría y reproducción citando AEMET.
- [AEMET OpenData](https://www.aemet.es/es/datos_abiertos/AEMET_OpenData),
  [documentación interactiva](https://opendata.aemet.es/dist/) y
  [nota legal](https://www.aemet.es/es/nota_legal): referencias oficiales a
  verificar junto con las condiciones de la clave. El acceso de esta revisión
  a la documentación pública quedó bloqueado por la pasarela de red CONNECT
  403. No se atribuye ese bloqueo al proveedor ni se inventa una cuota numérica
  a partir de él. La aprobación técnica puede revisar fixtures/política sin clave;
  la activación real exige comprobar condiciones/destinos y éxito controlado.

## Consecuencias

- (+) Contexto reproducible, ausencias interpretables y consultas independientes de una caída del proveedor.
- (+) Las descargas dependen del refresco y las estaciones configuradas, no del número de incidencias.
- (−) Una estación no garantiza el tiempo exacto en cada calle; puede no existir dato histórico elegible.
- (−) Metadatos y muestra están contrastados; faltan aceptación de este ADR/013 y verificación de condiciones/destinos antes de activar el proveedor.
- Revisar si aparece una observación posterior al reporte, una sustitución de ausencia por cero, cambio de foto por refresco o dependencia del alta respecto a AEMET. Son incumplimientos del diseño, no motivos para rebajar los checks.

## Verificación

Pruebas **previstas**, no ejecutadas de una integración AEMET existente:

- Reloj/fixtures: estación próxima sin dato válido y otra elegible; observación futura, agregados posteriores, unidades incompatibles, caducidad y ausencia. Resultado esperado: ninguna observación temporalmente inválida aceptada ni valor cero inventado.
- Fallo inyectado del proveedor con diez altas válidas: diez respuestas 201 y cero llamadas AEMET desde esas peticiones; los componentes urbanos útiles permanecen disponibles. El entorno de implementación debe declarar catálogo/datos iniciales y autenticación.
- Leer la foto antes/después de refrescar o purgar observaciones y repetir el evento: mismos valores/procedencia; cualquier dato ausente continúa explícito. No demuestra exactamente una vez ni resuelve la normalización pendiente.
- Validación externa con clave del equipo: estación, producto, metadatos, frecuencia y cuota reales. Registrar evidencia sin secretos; CI usa fixtures y no acredita esa comprobación.

El C4 conserva la fuente existente como **Futuro**, ahora identificada como AEMET OpenData. La base del microservicio ya existe por 012; no presentar la ingesta meteorológica ni la resolución remota como implantadas antes de verificarlas.
