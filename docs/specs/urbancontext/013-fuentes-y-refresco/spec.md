---
estado: borrador
modulo: urbancontext
rf: [RF21, RF22, RF23, RF26]
autor: Juanjo
fecha: 2026-12-26
---

# 013 · Fuentes urbanas y AEMET con persistencia y refresco

Refs #243, DD-002 y ADR-0017 (propuesto), 0022, 0025 y 0027 (aceptados).
Agrupa extracción, normalización, persistencia, refresco y resiliencia en una
sola spec, según la revisión de Fernando en #391. No pasa a plan hasta cerrar
las preguntas de producto/geo que afectan a este incremento.

## Objetivo y alcance

Alimentar la base propia de `services/external-data` sin descargar fuentes por
incidencia. Incluye barrios, distritos y paradas EMT verificadas en #170 y el
producto de observación AEMET que justifiquen las muestras oficiales.

Reutilizar los parsers y el cálculo existentes mediante una única implementación
geográfica; su empaquetado con Nacho se decide antes de mover código. No copiar
Haversine, polígonos o importadores para mantener dos versiones independientes.
RF04/callejero, relleno de incidencias históricas y contratos entre servicios
quedan fuera; el cableado de nuevas altas se concentra en la spec 014.

## Criterios de aceptación y pruebas previstas

1. Dadas las tres fuentes municipales identificadas, cuando se importan en la
   base propia, entonces se conservan ids, procedencia, geometrías WGS84 y
   formatos comprobados: ID_BARRIO/NOMBARRIO, ID_DISMUNI/NOMBRE y líneas EMT con
   paradas deduplicadas por codParada. Tests de parser con fixtures existentes
   y persistencia PostgreSQL; no se presume que los recuentos de #170 sean
   invariables en una descarga futura.
2. Dada la muestra AEMET con inventario/metadatos y huella, cuando se normaliza,
   entonces solo se interpretan los campos/unidades verificados; se distinguen
   ausencia, cero, instante/intervalo observado e ingesta. Tests con la muestra
   saneada, tipos inválidos y datos ausentes; no se generan observaciones falsas.
3. Dada una copia válida, cuando una descarga falla, está incompleta o es
   inválida, entonces no se publica una sustitución parcial ni se pierde la
   anterior. Tests transaccionales con fallo a mitad y reinicio.
4. Dado el mismo contenido descargado otra vez, cuando se reintenta o coinciden
   dos disparos, entonces no duplica datos y queda una versión coherente por
   fuente. Tests de idempotencia y concurrencia con PostgreSQL 16.
5. Dada la cadencia configurada y un reloj inyectado, cuando corresponde el
   refresco, entonces se ejecuta con exclusión de solapamiento, límites finitos
   y política de reintento/circuito de ADR-0025. Tests de timeout, 429 y
   Retry-After sin consumir intencionadamente cuota real.
6. Dado un proveedor caído, cuando el servicio atiende con su copia local,
   entonces liveness sigue UP y se informa antigüedad/calidad; no se atribuye
   fecha observada a una fuente municipal que no la publique. Tests de
   expiración y ausencia; D-UC4 permanece explícita.
7. Dados logs/métricas, cuando se importa o falla una fuente, entonces se
   distinguen última comprobación, último éxito, duración y errores por fuente
   de cardinalidad acotada; no aparecen claves AEMET, URLs con tokens,
   coordenadas ni identificadores personales. Tests de configuración y logs.

## Contrato, datos y eventos

Sin rutas públicas nuevas. La configuración de fuentes/cadencias se suministra
por entorno y las credenciales se mantienen privadas. Nombres y valores se
documentarán al aprobar el plan; no se añaden variables sin consumidor en 012.

Migraciones Flyway nuevas solo en la base externa: catálogos/versiones/estado
de importación y observaciones normalizadas con procedencia temporal. El modelo
meteorológico definitivo deriva de la muestra; no inventar campos o estaciones.
No se modifican migraciones integradas, ni se consultan bases ajenas.
La publicación del resultado de contexto se define exclusivamente en 014.

## Impacto, supuestos y preguntas abiertas

- [CONFIRMADO] Fuentes urbanas/TLS FNMT verificadas en #170; 012 proporciona
  proceso/BD/operación, sin aprobar este nuevo incremento.
- [CONFIRMADO] Muestras reales recibidas y contrastadas: [datos, metadatos,
  hashes y contrato](samples/README.md). Diez observaciones horarias de 6175X;
  ta/hr instantáneas y prec acumulada en la hora anterior, con unidades y
  opcionalidad oficiales. La consulta 6172X sin datos consta por el responsable,
  no por una respuesta de error adjunta. Clave privada, nunca necesaria en CI.
- [PENDIENTE] **Nacho/Juanjo:** empaquetado de la única implementación geo y
  extracción de parsers; detallar ficheros y pruebas del monolito antes de moverlos.
- [CONFIRMADO] Autoría AEMET y permiso de reproducción citándola, según metadatos.
  El contrato de campos ya puede revisarse con evidencia, no con supuestos.
- [CONFIRMADO] Operación de observación convencional por estación 6175X:
  `https://opendata.aemet.es/opendata/api/observacion/convencional/datos/estacion/6175X`.
  Descarga del 26/12/2026 a las 18:08 CET = 17:08 UTC, confirmada por Juanjo;
  último fint 14:00 UTC, antigüedad 3 h 08 min. No quedan pendientes ruta ni zona.
- [PENDIENTE] **Revisores de ADR-0017/Juanjo:** cobertura y límites de edad/distancia,
  cuota, retención y cadencia. No dar por hecho que la muestra sea fresca ni
  elegir límites para hacerla pasar.
- [PENDIENTE] **Nacho/Juanjo:** aprobar el contrato de descarga de dos pasos,
  URLs temporales/errores y preservación de la última copia de samples/README.md.
  Los parsers serán tolerantes con campos opcionales, sin inventar ceros.
- [PENDIENTE] **Nacho/Juanjo:** cadencias, frescura/retención y presupuesto total
  de llamadas/backoff compatibles con las condiciones del proveedor y el
  requisito de actualización periódica. Ninguno se presenta como valor aprobado.

Tras esas respuestas se prepara **un plan de esta spec**, con extracción,
persistencia, fuentes y refresco como pasos verificables, sin abrir otras specs
provisionales para cada parser/proveedor.
