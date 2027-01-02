# Exp2 · análisis oficial del intento3

Refs #238/#240. Juanjo, Windows/i7-9700/8CPU/≈16GiB; Docker/WSL≈10GiB.
Backend y PostgreSQL2CPU/2GiB cada uno; k6 2CPU/4GiB. Máximo rendimiento,
sin suspensión/hibernación, pantalla10min. v0.2.1/9934ae72f2fc80cbfef73350340662218c8049c3,
kit1.1.0,HS256,SLO2026-12-08,herramientas7ff6590e. Datasetv2:10000,semilla42,
2026-11-01; pool43750/prefijo10000 de José. Misma referencia/pools/fotos aisladas
aprobadas. El exporter observa urbanpulse_bench. No mide el microservicio nuevo.

## Integridad y alcance de verificación

Campaña31/12/2026 21:52:42UTC–01/01/2027 01:18:21UTC:3h25min39s.
Paquete554208bytes, SHA256
`bb6372e83831d1b7713af37f646013ebb195cd091643c18c7c932839a47068b5`.
Report SHA256 `fb15c4d752f4b9390a68d36c4d5662da5d7b49cadcf330190625c14dbc92d530`.

Contrastados291archivos recibidos y hashes de11manifiestos contra report.json;
33runId únicos/r1-r2-r3 y perfiles idénticos al tag. Recalculadas63filas desde
33summary con normalizeKitRun: coinciden exactamente con validated.json.
validateRuns acredita identidad/comparabilidad de cada tripleta; resourceCoverage
y assessCoverage acreditan recursos/host y series obligatorias. Monitores sin
error ni contenedores activos al cierre. Los33gzip no se transfirieron: su
verificación local figura en local-integrity.json; no se afirma haber repetido
aquí su descompresión/conteo. No se publican originales privados.

Las tablas derivadas están en [21combinaciones perfil/nivel](exp2-attempt3-levels.md)
y [63filas por repetición](exp2-attempt3-levels.csv). Se conserva
officialMeasurement=false del normalizador en originales: esa marca no decide
por sí sola autorización/validez; este documento identifica el conjunto analizado.

## Resultados

Cada nivel se mide120s en tres repeticiones; calentamiento30s, rampas/grace del
perfil congelado, pacing1s en cerrado. Cinco tandas de altas antes de seis de
mapa. Restauración verificada y reposo antes de cada repetición. Mapa abierto:
50VUs preasignados/100máximos, diez cuentas compartidas; altas con cuentas distintas.

| Condición | Throughput mediano/s | p95 mediano [mín–máx], ms | Descartes por repetición |
|---|---:|---:|---|
| Altas cerrado50VUs | 50,000 | 31,771 [30,474–31,795] | 0/0/0 |
| Altas fijo40/s | 40,008 | 6,660 [6,632–6,735] | 0/0/0 |
| Altas creciente40/s | 40,008 | 4,244 [4,194–4,325] | 0/0/0 |
| Mapa cerrado100VUs | 100,000 | 103,655 [93,659–120,788] | 0/0/0 |
| Mapa fijo160/s | 160,008 | 9,629 [9,215–16,613] | 0/0/0 |
| Mapa fijo320/s | 304,250 | 587,140 [574,224–592,094] | 1858–2039 |
| Mapa creciente320/s | 320,000 | 7,250 [7,217–7,426] | 0/0/0 |

573842peticiones medidas,5788descartes. Cero errores HTTP y fallos funcionales
en los63niveles. Todos cumplen SLO de solicitudes realizadas: p50<300ms,
p95<800ms,p99<1500ms,errores<1%. El check configurado rate>=0 no sustituye la
cuenta de fallos funcionales. No se promedian percentiles ni se mezclan niveles.

Fijo320: throughput303,017–304,525/s; descartes1858/1891/2039 en sus tres
repeticiones (rango4,84–5,31% según iniciadas+descartadas); VUs alcanzan100.
Los descartes no son respuestas HTTP ni ceros de latencia. Cumplir SLO no
significa atender toda la tasa: este nivel queda censurado por concurrencia.
No se declara≈304/s como capacidad sin pérdidas.

La meseta creciente320/s cumple sin pérdidas3/3. Es otra historia de carga:
no se oculta el fijo ni se atribuye la diferencia automáticamente a JIT,
calentamiento o caché. No hay un umbral único independiente del perfil.

## Escrituras y duplicados

Inicio10000 por restauración. Finales r1/r2 derivados de201 de todas las fases;
r3 SQL después de reposo coincide con10000+created201. Son recuentos conservados
por la automatización; los gzip permanecen en el PC para contraste adicional.

| Perfil | Final r1 derivado | Final r2 derivado | Final r3 SQL | Candidatos r3 |
|---|---:|---:|---:|---:|
| cerrado | 21131 | 21129 | 21128 | 7976 |
| fijo10 | 11231 | 11231 | 11231 | 390 |
| fijo20 | 12431 | 12430 | 12431 | 682 |
| fijo40 | 14831 | 14831 | 14831 | 1770 |
| creciente | 19188 | 19188 | 19189 | 5499 |

Candidatos son registros, no duplicados confirmados. No se inventan los de r1/r2.
La distribución sintética en círculos por distrito es limitación aceptada,
no acreditación de límites municipales ni precisión geográfica.

## Recursos y diagnóstico

k6 aporta latencias/throughput/SLO; Docker/host/Prometheus aportan recursos.
Máximos muestreados durante intervalos de carga k6, incluido calentamiento:

- Altas cerrado: backend129,42%CPU/644,7MiB,PG69,59%/297,3MiB;
  k6 207,50%/3125,25MiB. Creciente: k6 hasta3098,62MiB.
- Mínimo Windows muestreado3149,52MiB (altas creciente); swapWSL utilizado0
  en muestras de carga; sinOOM/error de monitor. No prueba ausencia de toda
  paginación Windows ni saturación sostenida a partir de picos aislados.
- Mapa fijo320: backend211,84%CPU,process_cpu_usage hasta1,11/33muestras≥0,95;
  Hikari10activas/83pendientes y adquisición media móvil hasta359,96ms.
  k6 110,14%CPU/134MiB;PG51,07%CPU.
- Mapa creciente: CPU normalizada backend≤0,7154,Hikari≤2activas/0pendientes;
  k6≤97,55%CPU/90,65MiB. Presión distinta a la tasa fija.

Docker100% es un núcleo; process_cpu_usage normaliza respecto a CPUs. En fijo320
hay evidencia compatible con presión de CPU/backend y espera de conexiones,
junto con censura100VUs. No identifica causa raíz única ni saturación de PG.
Sin deltas cgroup durante carga no se cuantifica throttling. Un muestreo SQL0
no prueba ausencia de actividad; huecos no se rellenan con cero.

## Conclusiones y pendientes

**Altas:**50/s en cerrado50VUs/pacing1s y40/s en llegada fija/creciente,
con SLO y sin pérdidas3/3. Son máximas cargas ensayadas que cumplen en cada
modelo, no capacidad máxima; no se extrapola50/s a un modelo abierto no medido.

**Mapa:**160/s es la mayor tasa fija ensayada sin pérdidas/SLO3/3;320/s cumple
solo como meseta final del creciente, y cerrado100VUs atiende100/s. Fijo320 es
censurado y pierde carga. No hay una cifra320/s sostenible universal.

Mesetas120s no acreditan estabilidad de horas. Orden fijo, calentamiento,
generador/servidor en un PC y datos sintéticos limitan generalización. No se
comparan cifras absolutas con Javier/AWS. Aumento de p95/colas en fijo320 es
degradación observable; no se inventa una políticaK/tolerancia adicional.

Seis pilotosv020 y cualificación fallida320v021 siguen preliminares. Intento1
MEMORY_SUSTAINED e intento2Ctrl+C/INTERRUPTED siguen preservados por separado,
sin seleccionar por SLO; disposición definitiva pendiente de Nacho.

Pendientes para cerrar: revisión de análisis/disposición y capturas Grafana de
repetición con p95 mediano por condición/nivel, con UTC/runId/fase/tablero/panel.
JSON históricos conservados no equivalen a capturas originales. No repetir
cargas por perder una captura. Para reproducir las tablas usar CSV y helpers
verifyArchive/validateRuns/resourceCoverage/normalizeKitRun sobre originales;
no agrupar varias mesetas con report.mjs global ni editar meta/summary.
