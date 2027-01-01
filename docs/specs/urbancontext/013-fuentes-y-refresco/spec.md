---
estado: aprobada
modulo: urbancontext
rf: [RF21, RF22, RF23, RF26]
autor: Juanjo
fecha: 2026-12-27
---

# 013 · Fuentes urbanas y AEMET con persistencia y refresco

Refs #243, DD-002, ADR-0017 (propuesto), ADR-0022/0025/0027 (aceptados).
Spec y [plan](plan.md) aprobados por Fernando en [#402](https://github.com/josejavigb/urbanpulse-/pull/402#pullrequestreview-6528910636), 28/12/2026.
La autorización inicial permite comenzar por paso2. El acuerdo posterior de
Nacho/Fernando sustituye la biblioteca por copias equivalentes por proceso y
aprueba Resilience4j propio; véase el plan actualizado. ADR-0017 conserva proposed hasta las dos
aprobaciones que exige su proceso; no se activa AEMET. Se mantienen 013 y 014.

## Objetivo y límites

Alimentar PostgreSQL propio de `services/external-data`, ya desplegable por
012/#391, con barrios, distritos, paradas EMT y observaciones AEMET. Ninguna
petición de alta/detalle descarga proveedores. Fuera: RF04/callejero, relleno
retrospectivo, recepción de contexto y cambios de fotos/distritos del monolito
(014). No se toca el entorno congelado de Exp2 ni la base de otros servicios.

## Fuentes, contrato y procedencia

- Fuentes municipales ya verificadas en #170: `ID_BARRIO/NOMBARRIO`,
  `ID_DISMUNI/NOMBRE`, geometrías WGS84 y líneas EMT con paradas deduplicadas
  por `codParada`. Mantener URLs y confianza FNMT existentes; no fijar como
  invariables los recuentos de una descarga anterior.
- AEMET: observación convencional de estación **6175X, Rincón de la Victoria**,
  operación pública y [muestras oficiales con hashes](samples/README.md).
  Diez observaciones del 26/12/2026, 05:00–14:00 UTC, descargadas a las
  17:08 UTC; último dato con 3 h 08 min de edad. No es tiempo real ni una
  garantía de retraso fijo. 6172X sin datos consta por Juanjo, sin sobre adjunto.
- Identidad `(stationId, observedAt)`; coordenadas/altitud/nombre de estación,
  `ingestedAt`, huella del contenido y procedencia/versiones de metadatos.
  `ta` °C y `hr` % son instantáneas; `prec` mm corresponde a los 60 minutos
  anteriores a `fint`. Conservar inicio/fin de ese intervalo. Los campos
  opcionales ausentes/null no son cero. Inicialmente no se exponen viento,
  presión ni mínimas/máximas: sus valores reales no están todos contrastados.
  Una fila sin `fint` válido no es temporalmente elegible; contabilizarla sin
  invalidar otras filas válidas. Temperatura finita, humedad 0–100 y lluvia
  finita no negativa; unidades incompatibles se rechazan.
- Atribución AEMET, enlace a su nota legal y estación en el resultado que
  utilice estos datos. No publicar claves ni URLs temporales. Retener los
  originales saneados de revisión sin alterar sus bytes.

## Política inicial configurable

Justificación y evidencia en [ADR-0017](../../../architecture/adrs/0017-incorporar-observaciones-aemet-al-contexto.md).
Son decisiones del cliente para esta entrega, no cuotas/SLA garantizados por
AEMET. Activación meteorológica sujeta a aprobación de ese ADR.

| Propiedad de entorno propuesta | Valor inicial | Semántica |
|---|---:|---|
| `EXTERNAL_DATA_URBAN_ENABLED` | false | Interruptor de despliegue; activar tras revisión sin llamadas en CI |
| `EXTERNAL_DATA_URBAN_REFRESH_INTERVAL` | PT24H | Refresco municipal, también al primer arranque sin copia |
| `EXTERNAL_DATA_URBAN_MAX_AGE` | PT48H | Edad desde última importación válida; no fecha observada municipal (D-UC4) |
| `EXTERNAL_DATA_AEMET_ENABLED` | false | Activación explícita con clave privada |
| `AEMET_API_KEY` | sin valor | Solo entorno/cabecera de la operación autenticada |
| `EXTERNAL_DATA_AEMET_STATIONS` | 6175X | Lista de estaciones verificadas; el presupuesto es global por clave |
| `EXTERNAL_DATA_AEMET_REFRESH_INTERVAL` | PT1H | Refresco en segundo plano, sin solapar ni bucles por incidencia |
| `EXTERNAL_DATA_AEMET_MAX_AGE` | PT6H | `0 <= reportedAt - observedAt <= 6 h` |
| `EXTERNAL_DATA_AEMET_MAX_DISTANCE_METERS` | 25000 | Distancia WGS84 al punto original del reporte, inclusiva |
| `EXTERNAL_DATA_AEMET_RETENTION` | P7D | Observaciones normalizadas; no purga fotos/recibos de 014 |
| `EXTERNAL_DATA_AEMET_MAX_CALLS_PER_HOUR` | 6 | Tope local global: operación, datos, metadatos y todos los reintentos |
| `EXTERNAL_DATA_AEMET_CONNECT_TIMEOUT` | PT2S | Conexión finita |
| `EXTERNAL_DATA_AEMET_READ_TIMEOUT` | PT5S | Lectura finita por llamada |
| `EXTERNAL_DATA_AEMET_MAX_RETRIES` | 1 | Un reintento transitorio adicional, siempre dentro del presupuesto |

Validar al arrancar: duraciones/distancia/presupuesto positivos, retención no
inferior a maxAge, estación no vacía, clave no vacía si enabled; desactivado
no realiza llamadas ni invalida el catálogo urbano. Los valores menores que
el presupuesto necesario para completar las estaciones configuradas se
rechazan antes de HTTP (mínimo3por estación, sin garantizar margen para retries).
La selección elige la estación más cercana **entre las elegibles**; a igual
distancia, stationId y observedAt más reciente dan desempate estable. Para cada
estación se usa la observación elegible más reciente. No usar observaciones o
finales de intervalo futuros. Distancia y edad se preservan para lectura; no
se afirma cobertura de toda Málaga ni meteorología exacta de cada calle.

## Descarga, persistencia y fiabilidad

Contrato HTTP AEMET contrastado por Juanjo el30/12: ver
[cabeceras/charset/hashes](samples/aemet-cabeceras-20261230.md). Solo datos
acepta además text/plain;charset=ISO-8859-15. Operación/metadatos mantienen
JSON UTF8; el resto de MIME/charsets no se amplía. Decodificación estricta
según declaración; hashes de bytes originales y ninguna URL temporal persistida.

Tras fallo municipal, siguiente intento a15min, como confirma Fernando en#402;
tras éxito se conserva el intervalo municipal configurado (PT24H inicial).
No se reinicia ni borra una copia válida para forzar descargas. La regresión
prueba primera descarga fallida,899s sin reintentar,900s recuperable y cadencia
diaria después del éxito.

Dos pasos: GET autenticado de la operación oficial, validando HTTP y `estado`
del sobre; descarga inmediata de `datos`/`metadatos`. No se guarda ni reutiliza
la URL temporal como identidad. TLS verificado y lista permitida inicial
`https://opendata.aemet.es:443`, sin userinfo ni redirecciones arbitrarias.
Clave solo en la primera petición. Límites de cuerpo: datos 2 MiB, metadatos
256 KiB. Un destino distinto exige verificarlo antes de ampliar configuración.

Resilience4j existente (ADR-0025), sin librería alternativa: timeout/5xx pueden
reintentarse una vez con espera acotada; 429 respeta `Retry-After` y pausa
persistida (si falta/no es válido, hasta el siguiente ciclo, al menos 1 h).
401/403 de operación alertan como configuración y no provocan bucle. 404/sin
datos no demuestra que la estación no exista; no borra datos aún elegibles.
403/404 de URL temporal permite obtener un sobre nuevo dentro del mismo
presupuesto; no confundirlo con fallo de autenticación de la operación.

Persistir contador de presupuesto y `nextAllowedAt`, compartidos por clave en
la BD propia, sin guardar la clave: reinicio/concurrencia no reinician el
presupuesto. Un arranque no descarga antes de tiempo. Máximo un refresco activo
por fuente mediante exclusión PostgreSQL sin retener conexión mientras hay
HTTP. Cada éxito actualiza atómicamente la copia válida; descarga incompleta,
JSON inválido o fallo de persistencia conservan la anterior. Misma huella no
crea otra versión; un contenido corregido para `(stationId, observedAt)`
actualiza la copia importada, nunca una foto ya aceptada. Las observaciones
normalizadas se purgan tras 7 días; no se persisten cuerpos crudos, claves ni
URLs temporales. Todas las migraciones son nuevas y solo de la BD externa.

## Criterios de aceptación

1. **Dadas** las tres fuentes municipales verificadas, **cuando** se importan,
   **entonces** se conservan ids, procedencia, geometrías y deduplicación EMT,
   con la misma implementación de parser/geo por proceso y resultados equivalentes, sin dependencia
   del servicio hacia entidades/repositorios del monolito.
2. **Dadas** las muestras AEMET, **cuando** se normalizan, **entonces** se
   conservan unidades/intervalos/estación/fechas y ausencia, sin ceros falsos
   ni aceptar una fila temporalmente inválida.
3. **Dadas** estaciones/observaciones, **cuando** se selecciona para punto y
   reportedAt originales, **entonces** se cumplen los límites inclusivos de
   edad/distancia y no hay datos futuros; si ninguna sirve, hay ausencia.
4. **Dada** una copia válida, **cuando** falla cualquier descarga/persistencia,
   **entonces** no hay sustitución parcial ni pérdida de la última copia; su
   elegibilidad se calcula sin ocultar antigüedad.
5. **Dado** contenido repetido o dos disparos/reinicio, **cuando** se importa,
   **entonces** no se duplica ni solapa y se respeta presupuesto/pausa persistidos.
6. **Dada** la política de refresco/errores, **cuando** el reloj avanza,
   **entonces** respeta cadencia, 429/Retry-After, expiración y máximo de llamadas;
   nunca envía clave a una segunda URL ni sigue un destino arbitrario.
7. **Dada** retención/caída del proveedor, **cuando** se purga o consulta salud,
   **entonces** se retiene solo lo debido; liveness sigue UP y se informa
   disponibilidad/último éxito/edad sin confundir ausencia con cero.
8. **Dados** logs/métricas/configuración, **cuando** hay éxito/fallo,
   **entonces** se observan duración, descartes de registros, última comprobación
   y último éxito por fuente de cardinalidad finita, sin secretos, coordenadas
   ni etiquetas por incidencia/estación arbitraria. Clave ausente con enabled
   falla al arrancar. La ingesta se prueba con PostgreSQL 16 y HTTP simulado.

Sin rutas de negocio nuevas: OpenAPI externo conserva únicamente lo implementado.
014 define recepción/foto. C4 solo marca realizada la ingesta tras implementarla.

## Decisiones para revisión, sin reabrir acuerdos

- [CONFIRMADO] Fernando delegó edad/distancia/frecuencia; los valores anteriores
  concretan esa autorización. Muestras, operación, fecha/unidades y atribución
  verificadas. No se vuelve a pedir la clave ni esos acuerdos.
- [CONFIRMADO] Fernando aprueba spec/plan y ADR-0017 el28/12; Nacho rechaza
  libs/urban-data por impacto de build y propone una copia por proceso. Fernando
  [acepta explícitamente la alternativa y Resilience4j2.4.0](https://github.com/josejavigb/urbanpulse-/pull/402#issuecomment-8155710234).
  El plan se adapta sin modificar el monolito, crear biblioteca o cambiar CI.
  Las mismas pruebas/fixtures verifican equivalencia; Nacho formaliza la regla
  común de ADR-0006/AGENTS.md que ofreció. No se le pide aprobar otra biblioteca.
- [IMPLEMENTADO] Persistencia, copias geo/parser, descarga/normalización municipal,
  selección meteorológica y ciclo explícito AEMET con presupuesto, pausa y
  Resilience4j. No implica programación/activación de proveedores ni entrega014.
  ADR-0017 sigue proposed hasta la aceptación formal restante.
- [VALIDACIÓN EXTERNA] No se acredita cuota contractual ni plazo de URLs con
  estas muestras. La consulta de documentación pública desde esta comprobación
  quedó bloqueada por la pasarela de red (CONNECT 403), no por AEMET. El límite
  local conservador no sustituye las condiciones del proveedor; confirmar su
  documentación aplicable antes de activar la clave. CI no consume cuota real.
