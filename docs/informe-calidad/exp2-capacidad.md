# Experimento 2 · Capacidad

**Responsable:** Juanjo · **Issues:** #238 (campaña), #182/#184 (preparación), #240 (informe) · **Estado:** metodología preparada; campaña oficial sin ejecutar.

Sigue la [plantilla común](plantilla-experimento.md), el [README](README.md), el [DD-007](../design-docs/DD-007-observabilidad-sli-slo.md) y [search/010](../specs/search/010-adaptacion-analisis/informe-template.md). Las pruebas de integración previas de #340 no son resultados oficiales ni rellenan las tablas de este informe.

## 1. Pregunta

¿Con cuántos usuarios, o con qué tasa de llegada fija y creciente, deja la API de cumplir sus SLO? Se distinguirán carga ofrecida, carga realmente atendida y limitación del generador. No se buscará un máximo físico por extrapolación.

Operaciones independientes: `incident_map` (`GET /api/v1/search/map-incidents`, OPERATOR) y `create_incident` (`POST /api/v1/incidents`, CITIZEN). No se mezclan las latencias de ambas ni se consulta el detalle por cada punto. El pico mixto corresponde al experimento 3 de Javier.

Los umbrales proceden de `scripts/performance/kit/slo.mjs` (versión actual `2026-12-08`): para ambas operaciones p50 < 300 ms, p95 < 800 ms, p99 < 1500 ms; error HTTP < 1 % fuera de la línea base. Antes de medir se registrará la versión efectiva acordada tras exp1. Los fallos de checks se informan aparte; un 4xx inesperado no es éxito funcional aunque no cuente como error HTTP. No se inventa un SLO de descartes.

## 2. Diseño

| Modelo | Variable de carga | Qué permite observar |
|---|---|---|
| Cerrado, `ramping-vus` | VUs crecientes y pacing registrado | Throughput y latencia mientras los propios tiempos de respuesta limitan el ritmo |
| Abierto, `constant-arrival-rate` | Una tasa fija por configuración | Si se sostiene la tasa ofrecida y cuántas iteraciones no pueden iniciarse |
| Abierto, `ramping-arrival-rate` | Tasas crecientes con mesetas | Evolución de las métricas por nivel sin confundir rampas con régimen estable |

Una operación por ejecución; al menos **tres repeticiones por configuración**, con la misma referencia restaurada, máquina, recursos, cuentas, kit y SLO. No se cambian índices, pool, ejecutores, histogramas ni consumidores para hacer pasar la prueba. El volumen de datos se mantiene fijo dentro de cada comparación.

### Configuración que se debe cerrar antes de medir

| Parámetro | Regla y procedencia | Valor oficial |
|---|---|---|
| Código y entorno | Tag/SHA de #234, máquina común y límites efectivos | No disponible: v0.2.0 sin congelar |
| Dataset | Tamaño, semilla, fecha, versión, Flyway, huella y `verified_at` de José | Pendiente de la referencia congelada |
| Carga | Secuencia creciente de VUs o tasas; cada rampa seguida de su meseta | Pendiente del presupuesto y línea base congelados |
| Duraciones y pacing | En JSON del perfil, idénticos entre repeticiones; ≤50 min con márgenes | Pendientes; no usar ejemplos sintéticos como valores oficiales |
| Análisis de degradación | Baseline comparable, métrica, tolerancia y K ventanas consecutivas antes de ver resultados | No acordado; sin ello no se declara un punto de degradación |
| SLO | Versión del kit acordada tras exp1; no editar durante la campaña | Registrar versión definitiva |
| Muestras de altas | Archivo aprobado, origen, distribución, huella, particiones y capacidad total | Pendiente de validación con José |

El artefacto operativo es `operations.json`, generado del perfil, con `parameters.profile`, `capacity.levels`, duraciones y huella de muestras. El presupuesto VU se dimensionará con la duración de iteración observada en la línea base y la tasa prevista, dejando margen explícito. No se utiliza solo la latencia HTTP si la iteración incluye pacing. Antes de fijar tasas finales se comprobará que caben cuentas, muestras y recursos del generador; si no, se coordina el cambio o se informa del límite, no se oculta.

### Cuentas y datos de escritura

El dataset **v2 disponible en develop** habilita hasta 50 ciudadanos y 10 operadores distintos. El adaptador actual rechaza más de 50 VUs de altas o 10 de mapa; no comparte cuentas silenciosamente. `preAllocatedVUs ≤ maxVUs` y el presupuesto máximo debe caber en el conjunto correspondiente. Estos son límites disponibles, **no capacidad medida del servidor**. Si la campaña necesita superarlos, José/Nacho deberán publicar las cuentas necesarias antes de fijar el perfil; no se generan usuarios fuera del procedimiento de datos.

El pool contiene `id`, `categoryId`, `latitude`, `longitude`, con puntos e identificadores únicos. José/Juanjo contrastarán cobertura municipal, reparto por categorías/zonas y proximidad a las incidencias existentes y entre nuevas altas de la misma categoría en la ventana de duplicados. No basta usar títulos distintos, dibujar una cuadrícula ni reciclar puntos precargados. La proporción de duplicados intencionada se documenta; no se elimina un trabajo real de la aplicación para mejorar resultados.

`validateSamples` comprueba estructura/unicidad; **no acredita representatividad espacial**. La validación geométrica reutiliza `shared.geo`, sin reimplementar Haversine en JS. Se registran fuente, validación, semilla/orden y SHA-256 del archivo. Cada escenario, incluido calentamiento, recibe una partición disjunta de `samplesPerScenario`; si se agota, se aborta e invalida la repetición. El margen considera también iteraciones durante gracefulStop. Ningún pool está aprobado como definitivo en este informe.

### Versión de datos y reportes

#353 propone `reports` y **scriptVersion 3**, pero sigue en borrador y no está integrada. La API de nuestras operaciones no cambia en su PR 1; sí cambia el coste de alta (un reporte persistido más) y la huella/esquema de la referencia. No se compara con v2 como si fuera el mismo sistema.

Si #353 se integra **antes** de congelar, ejecutar `./mvnw clean`, regenerar/verificar las plantillas y coordinar con Nacho la regla del README común que hoy exige v2. Si se integra después, la campaña de v0.2.0 mantiene su código/dataset congelados; una medición de v3 sería otra condición o campaña identificada. Nunca importar una plantilla de la rama borrador como base oficial ni mezclar huellas.

### Fases y suficiencia de evidencia

El adaptador del kit separa calentamiento (por defecto 30 s, 1 VU y pacing de 1 s o el explícito del modelo cerrado), rampas y mesetas; el perfil oficial fijará sus duraciones. `gracefulStop` queda entre escenarios para no mezclar respuestas tardías. Rampas llevan `stable=false`; solo las mesetas son candidatas a capacidad sostenida.

Ventanas de **10 s**, al menos **100 muestras** y `complete=true`, sin interpolar desde Prometheus. Un nivel bajo puede no alcanzar 100 muestras por ventana: es «no verificable», no incumplimiento ni ausencia de degradación. Alargar una meseta no aumenta las muestras de cada ventana; no se cambia el mínimo a posteriori. Para conclusiones sostenidas se requiere la política K predeclarada y ventanas consecutivas sin huecos. El resumen por nivel se evalúa por separado, con su suficiencia y tres repeticiones comparables; no reemplaza evidencia temporal que falta.

## 3. Cómo reproducirlo

Solo después de #234 y con el manifiesto acordado. Comandos desde la raíz; `perfil.json` y, para altas, `muestras.json` son entradas aprobadas con huella, no archivos ya publicados aquí:

```bash
git switch --detach v0.2.0
./mvnw clean
node scripts/volume-data/volume.mjs generate --size <N>
node scripts/volume-data/volume.mjs verify urbanpulse_ref_<N>
mkdir -p scripts/performance/exp2-capacity
# Mapa:
node scripts/performance/block2/capacity-config.mjs perfil.json > scripts/performance/exp2-capacity/operations.json
# Altas, en su ejecución separada:
node scripts/performance/block2/capacity-config.mjs perfil.json muestras.json > scripts/performance/exp2-capacity/operations.json
cp muestras.json scripts/performance/exp2-capacity/samples.json
# Una condición distinta por operación/modelo; nombre de ejemplo, no tasa oficial:
CONDICION=map-arrival-fixed
node -e 'const f=require("node:fs"),p=process.argv[1],c=JSON.parse(f.readFileSync(p));c.conditions={[process.argv[2]]:c.conditions.base};f.writeFileSync(p,JSON.stringify(c,null,2))' scripts/performance/exp2-capacity/operations.json "$CONDICION"
scripts/performance/run.sh exp2-capacity 3 --condition "$CONDICION" --size <N>
# <grupo> contiene solo las tres repeticiones comparables del mismo perfil/nivel:
node scripts/performance/kit/report.mjs <grupo> > docs/informe-calidad/resultados/exp2-<condicion>-<nivel>.md
```

Las líneas de mapa y altas son alternativas, no dos configuraciones que se sobrescriban sin conservarlas; para altas se usa otra condición. El ejemplo usa `<N>`/`<condicion>`/`<nivel>` como parámetros pendientes. Configuración de servicios/JWT fuera de resultados según [guía del kit](../../scripts/performance/README.md); nunca escribir tokens o credenciales en el informe.

En llegada fija, la condición identifica operación/modelo/dataset/recursos; la tasa varía como **nivel**, manteniendo el resto constante. Se agrupan los tres directorios de ejecución de cada tasa en un subdirectorio propio antes de llamar a `report.mjs`, conservando runId y meta sin editarlos. No pasar el contenedor de varios niveles al informe común: daría parámetros o repeticiones incompatibles. El índice del adaptador enlaza esos artefactos y permite variar solo `profile.rate` entre niveles; si cambia duración, presupuesto, dataset o máquina, es otra campaña. En rampas, la tabla global de tres perfiles idénticos no sustituye los summaries de sus escenarios estables.

El runner para backend, restaura la referencia, arranca `dev,perf`, escribe `meta.json`, confirma histogramas y espera dos scrapes recientes de reposo antes de ejecutar. Si no puede restaurar, autenticar, validar la configuración o alcanzar reposo, no se usa el ensayo. Se registra código/SHA limpio, versiones, huella, recursos, cuentas, operación y repetición. Los eventos/consumidores, fuentes y SMTP mantienen la misma configuración declarada en todas las repeticiones.

Para cada nivel estable se usan el escenario y duración declarados en su meta, nunca el summary global de varias cargas:

```bash
node scripts/performance/block2/kit-samples-cli.mjs --samples <run>/<operacion>/samples.json.gz --config <run>/meta.json
node scripts/performance/block2/kit-results-cli.mjs run --operation <operacion> --scenario <escenario> --meta <run>/meta.json --summary <run>/<operacion>/summary.json
node scripts/performance/block2/kit-results-cli.mjs capacity --operation <operacion> --input niveles.json
node scripts/performance/kit/privacy.mjs scripts/performance/results/exp2-capacity/base
```

`niveles.json` enlaza carga/unidad y los artefactos de cada repetición/escenario según [ANALYSIS.md](../../scripts/performance/block2/ANALYSIS.md). Solo datos existentes: no ejecuta HTTP. Los contadores sin etiquetas propias se enlazan al escenario declarado antes del exportador oficial; no se reconstruyen descartes desde errores HTTP.

**Tabla común y análisis por nivel:** `report.mjs` produce las tablas comunes por operación/condición para `resultados/`. Si una repetición recorre varios niveles, ese resumen global no prueba un nivel: se acompaña con la salida por escenario del adaptador, identificada como tal y sin inventar percentiles. La mediana/rango entre repeticiones se calcula para la misma métrica/nivel, no se fusionan percentiles. Ninguna tabla está generada todavía para esta campaña.

## 4. Resultados

**Sin resultados oficiales.** Tag/SHA, tamaños, perfiles, tres repeticiones y sus tablas: pendientes. No se sustituyen por números de fixtures ni de los humos de integración. No hay un punto de capacidad ni un incumplimiento declarado.

## 5. Variabilidad y `dropped_iterations`

Por nivel y repetición se guardarán N, tasa ofrecida/atendida, p50/p95/p99 del summary, error HTTP, fallos funcionales, descartes e interrumpidas. Mediana y mínimo–máximo entre al menos tres repeticiones únicas y comparables; sin medias de percentiles ni comparación entre campañas/roles/versiones distintos. Repeticiones incompletas, datos agotados, fallo de setup, SHA sucio o metadatos incompatibles se descartan con su motivo, sin sustituirlas por cero.

En modelo abierto, los descartes son iteraciones programadas **no iniciadas**, sin respuesta HTTP; su denominador es iniciadas + descartadas cuando los contadores lo acreditan. La carga teórica se obtiene de tasa×tiempo o integral por etapas, pero la contabilidad usa los contadores reales: márgenes y fronteras pueden producir redondeos. En el cerrado no se atribuye un descenso de throughput automáticamente a descartes; un contador ausente no se rellena con cero.

Un aumento de descartes puede indicar VUs insuficientes, saturación del generador o del servidor. Se cruzará con tasa atendida, duración de iteración, VUs, CPU k6 y métricas del servidor. Si el límite fue el presupuesto de cuentas/generador, se declara censura del ensayo y no un cuello de botella de la API. Si no se alcanza un incumplimiento dentro del rango válido, se informa solo la carga máxima ensayada que cumple, sin extrapolar.

## 6. Observabilidad

Datos de k6: latencias oficiales, throughput, errores/checks y descartes. Datos del servidor: exclusivamente observabilidad común. Correlacionar por rango UTC, operación/ruta plantilla e instancia, con reinicios y desfase identificados. Scrapes de 15 s no justifican valores dentro de cada ventana k6 de 10 s; huecos no son cero.

Capturas previstas en *Monolito* y *Base de datos del monolito*: latencia HTTP frente a k6, peticiones, CPU/memoria/GC, Hikari activo/pendiente/adquisición, conexiones/esperas PostgreSQL, bloqueos/consultas y colas/outbox por listener. Registrar trabajo de contexto urbano y duplicados donde haya métricas; si falta instrumentación específica, declararlo, no inventar una serie ni atribuir causalidad a un agregado.

`incidents_creation_total{location_source="MAP"}` contrasta altas confirmadas durante el horizonte, separando calentamiento y SQL precargado; un incremento no es una latencia. Vigilar reinicios de contadores. El vaciado posterior del trabajo asíncrono se registra antes de la siguiente restauración, sin convertirlo en la métrica de recuperación del experimento 3.

Las gráficas serán capturas de Grafana, sin código propio, de la repetición con p95 mediano de cada operación/condición. Pie obligatorio: tablero/panel, UTC exacto, operación/nivel, condición y repetición. Capturas y tablas permanecen pendientes.

## 7. Conclusiones

**Pendientes de campaña.** Se responderá con el primer nivel que incumple sostenidamente la política acordada, el máximo ensayado que cumple todos los SLO en tres repeticiones comparables y su variabilidad. Inicio de degradación respecto a baseline e incumplimiento absoluto de SLO son conclusiones distintas; si faltan políticas/muestras, se dirá «no verificable».

Hipótesis a contrastar, no conclusiones: pool Hikari, PostgreSQL, CPU/GC, generador y trabajo asíncrono de contexto/duplicados. Correlación temporal no demuestra causa. No se propone optimización antes de obtener evidencia.

Límites: una máquina compartida por generador/aplicación, presupuestos de cuentas/muestras, dataset/distribución concretos, coste distinto según rol, estado de consumidores y versión del modelo. No se generaliza a AWS ni a una base de mayor volumen. La versión congelada y los cambios de v2 a v3 se identifican explícitamente.
