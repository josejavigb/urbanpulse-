# Experimento 2 · Capacidad

**Responsable:** Juanjo · **Issues:** #238 (campaña), #182/#184 (preparación), #240 (informe) · **Estado:** v0.2.0 congelada; campaña oficial pendiente de ejecutarse en el ordenador del responsable.

Sigue la [plantilla común](plantilla-experimento.md), el [README](README.md), el [DD-007](../design-docs/DD-007-observabilidad-sli-slo.md) y [search/010](../specs/search/010-adaptacion-analisis/informe-template.md). Las pruebas de integración previas de #340 no son resultados oficiales ni rellenan las tablas de este informe.

## 1. Pregunta

¿Con cuántos usuarios, o con qué tasa de llegada fija y creciente, deja la API de cumplir sus SLO? Se distinguirán carga ofrecida, carga realmente atendida y limitación del generador. No se buscará un máximo físico por extrapolación.

Operaciones independientes: `incident_map` (`GET /api/v1/search/map-incidents`, OPERATOR) y `create_incident` (`POST /api/v1/incidents`, CITIZEN). No se mezclan las latencias de ambas ni se consulta el detalle por cada punto. El pico mixto corresponde al experimento 3 de Javier.

Los umbrales proceden de `scripts/performance/kit/slo.mjs` (versión actual `2026-12-08`): para ambas operaciones p50 < 300 ms, p95 < 800 ms, p99 < 1500 ms; error HTTP < 1 % fuera de la línea base. Se conserva la versión 2026-12-08 del kit 1.0.0 de v0.2.0; no se copia el kit 1.1.0 de #380 ni se modifica el SLO a partir de resultados de otra máquina. Los fallos de checks se informan aparte; un 4xx inesperado no es éxito funcional aunque no cuente como error HTTP. No se inventa un SLO de descartes.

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
| Código y entorno | v0.2.0, máquina de Juanjo (#369) y límites efectivos | SHA 0caed20e6d7322adeb5eec5608a46eb3f54c324b; i7-9700, 8 núcleos/hilos, 15,94 GiB; Docker 8 CPU/7,72 GiB. Cuotas propuestas: backend 2 CPU/2 GiB, PostgreSQL 2 CPU/2 GiB, k6 2 CPU/1,5 GiB y telemetría acotada; validar con ensayo |
| Dataset | Script v2 del tag, semilla/fecha/huella y `verified_at` | Propuesta: 10.000, semilla 42, fecha 2026-11-01; confirmar referencia con José |
| Carga | Secuencia creciente de VUs o tasas; cada rampa seguida de su meseta | Propuesta: altas 10/25/50 VUs, mapa 2/5/10; tasas 10/20/40/s. 100 VUs y mapa >10 no caben en las cuentas del kit congelado |
| Duraciones y pacing | En JSON del perfil, idénticos entre repeticiones; ≤50 min con márgenes | Propuesta: mesetas 120 s, rampas 15 s, warmup 30 s, grace 5 s; pacing cerrado 1 s. Pendiente del ensayo |
| Análisis de degradación | Baseline comparable, métrica, tolerancia y K ventanas consecutivas antes de ver resultados | Propuesta de Nacho en #370 adoptada para revisión: K=3×10 s, p95 >2× referencia local; confirmar en ≥2/3 repeticiones. Incumplimiento sostenido p95 >=800 ms o errores >=1 %, separado de degradación |
| SLO | Versión del kit acordada tras exp1; no editar durante la campaña | Fijada: 2026-12-08 / kit 1.0.0 |
| Muestras de altas | Archivo aprobado, origen, distribución, huella, particiones y capacidad total | 43.750 reservadas como máximo, con particiones/prefijos representativos; pendiente de validación con José |

Generar `operations.json` desde el perfil: registra niveles, duraciones y huella de muestras. Dimensionar los VUs con la duración de iteración de exp1, incluido pacing, y la tasa prevista. Comprobar cuentas, muestras y recursos antes de fijar las tasas.

### Cuentas y datos de escritura

El dataset **v2 de la campaña v0.2.0** habilita 50 ciudadanos y 10 operadores distintos. El adaptador rechaza presupuestos superiores y exige `preAllocatedVUs ≤ maxVUs`. Son límites del dataset, **no capacidad del servidor**. Si resultan insuficientes, informar censura y acordar con José/Nacho el presupuesto/versionado; no ampliar cuentas ni quitar límites en la etiqueta congelada.

El pool contiene `id`, `categoryId`, `latitude`, `longitude`, con puntos e identificadores únicos. José/Juanjo validarán cobertura de Málaga, categorías y proximidad entre altas y datos existentes. Títulos distintos o una cuadrícula no evitan duplicados artificiales. Documentar la proporción de duplicados prevista.

`validateSamples` comprueba estructura/unicidad, **no representatividad**. Reutilizar `shared.geo` para geometría y registrar origen, validación, semilla/orden y SHA-256. Reservar particiones disjuntas por escenario, incluido calentamiento y margen de gracefulStop. Agotar muestras invalida la repetición. El pool definitivo sigue pendiente. Al reducir niveles y tasa máxima, sin acortar mesetas ni reciclar posiciones, la reserva cerrada baja de 91.000 a 43.750 y la creciente de 90.000 a 35.000. El crecimiento de la BD durante las altas es un factor de confusión: José debe confirmar 10.000 o una referencia mayor antes de medir; no se cambia tras ver resultados.

### Versión de datos y reportes

La campaña usa exclusivamente **v0.2.0, scriptVersion 2, HS256 y el kit de esa etiqueta**. #353/v3 y RS256 pertenecen a etapa 4. Según #358, generar la referencia con el script de la etiqueta medida y conservar su versión y huella en `meta.json`. Todas las condiciones y repeticiones se ejecutan en el ordenador de Juanjo (#369); no se comparan valores absolutos con otras máquinas ni se toma exp1 de otro ordenador como baseline de degradación.

### Fases y suficiencia de evidencia

Separar calentamiento (predeterminado: 30 s, 1 VU), rampas y mesetas, con pacing explícito y gracefulStop entre escenarios. Solo las mesetas (`stable=true`) cuentan como capacidad sostenida.

Exigir ventanas de **10 s**, **100 muestras** y `complete=true`, además de K ventanas consecutivas predeclaradas. El PDF original del profesor (experimento 2 y pautas finales) respalda los tres ejecutores y deja 10/25/50/100 VUs como orientación ajustable. No se afirma haber medido niveles que exceden cuentas. Si faltan muestras, informar «no verificable»; alargar la meseta no aumenta muestras por ventana. No interpolar desde Prometheus ni sustituir evidencia temporal por un summary global.

## 3. Cómo reproducirlo

La etiqueta ya existe. Los [comandos e inventario de la campaña](../specs/search/009-capacidad-picos/campaign-v020/COMMANDS.md) separan el checkout congelado de develop e incluyen diez perfiles preliminares, inventario Windows, cuotas concretas propuestas, ensayo sin escrituras, archivo en E: y particiones reducidas. Falta ejecutar el ensayo local y confirmar tasas/referencia/muestras con Nacho/José. La guía estima 142 min de carga, unas 4–6 h con preparación y 10 GiB adicionales de margen en C:, que deben contrastarse con el ensayo. Los siguientes comandos usan únicamente el kit de v0.2.0 y entradas aprobadas con huella:

```bash
git switch --detach v0.2.0
./mvnw clean
node scripts/volume-data/volume.mjs generate --size <N>
node scripts/volume-data/volume.mjs verify urbanpulse_ref_<N>
mkdir -p scripts/performance/exp2-capacity
# Una condición por operación/modelo; nombre de ejemplo, no tasa oficial:
CONDICION=map-arrival-fixed
# Mapa:
node scripts/performance/block2/capacity-config.mjs perfil.json --condition "$CONDICION" > scripts/performance/exp2-capacity/operations.json
# Altas, en su ejecución separada:
node scripts/performance/block2/capacity-config.mjs perfil.json muestras.json --condition "$CONDICION" > scripts/performance/exp2-capacity/operations.json
cp muestras.json scripts/performance/exp2-capacity/samples.json
scripts/performance/run.sh exp2-capacity 3 --condition "$CONDICION" --size <N>
# <grupo> contiene solo las tres repeticiones comparables del mismo perfil/nivel:
node scripts/performance/kit/report.mjs <grupo> > docs/informe-calidad/resultados/exp2-<condicion>-<nivel>.md
```

Elegir mapa **o** altas; para altas, cambiar la condición. `<N>`/`<condicion>`/`<nivel>` siguen pendientes. Configurar servicios/JWT según la [guía del kit](../../scripts/performance/README.md), sin guardar credenciales en resultados.

En llegada fija, agrupar las tres repeticiones de **cada tasa** para `report.mjs`, sin editar runId ni meta. Solo varía `profile.rate`; cambiar duración, presupuesto, dataset o máquina exige otra campaña. En rampas, usar summaries de escenarios estables para comparar niveles.

El runner restaura la referencia y comprueba configuración, autenticación y reposo. Si falla, invalidar el ensayo. Mantener constantes consumidores, fuentes y SMTP; registrar SHA limpio, versiones, huella, recursos, cuentas y repetición en meta.

Para cada nivel estable se usan el escenario y duración declarados en su meta, nunca el summary global de varias cargas:

```bash
node scripts/performance/block2/kit-samples-cli.mjs --samples <run>/<operacion>/samples.json.gz --config <run>/meta.json
node scripts/performance/block2/kit-results-cli.mjs run --operation <operacion> --scenario <escenario> --meta <run>/meta.json --summary <run>/<operacion>/summary.json
node scripts/performance/block2/kit-results-cli.mjs capacity --operation <operacion> --input niveles.json
node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDICION"
```

`niveles.json` enlaza carga y artefactos por repetición/escenario según [ANALYSIS.md](../../scripts/performance/block2/ANALYSIS.md). Las CLI solo analizan archivos; no ejecutan HTTP ni reconstruyen descartes desde errores.

Publicar la tabla común y el análisis por escenario/nivel como salidas distintas. Comparar mediana/rango de la misma métrica y nivel; no fusionar percentiles. Las tablas oficiales siguen pendientes.

## 4. Resultados

Ensayo preliminar de procedimiento comunicado por el responsable:
[registro separado](../specs/search/009-capacidad-picos/campaign-v020/pilot-20261219.md).
No se incorpora a las tablas oficiales ni acredita máximos de consumo de k6;
no sustituye la campaña ni sus tres repeticiones por configuración.

**Sin resultados oficiales.** Tag/SHA, tamaños, perfiles, tres repeticiones y sus tablas: pendientes. No se sustituyen por números de fixtures ni de los humos de integración. No hay un punto de capacidad ni un incumplimiento declarado.

## 5. Variabilidad y `dropped_iterations`

Por nivel: N, tasa ofrecida/atendida, p50/p95/p99, errores HTTP, checks, descartes e interrumpidas. Presentar mediana y mínimo–máximo de tres repeticiones comparables, sin promediar percentiles. Excluir ensayos inválidos con su motivo; nunca sustituirlos por cero.

En modelo abierto, los descartes son iteraciones **no iniciadas**, sin respuesta HTTP. Usar descartadas / (iniciadas + descartadas) cuando existan ambos contadores; tasa×tiempo es solo la carga teórica. En cerrado, menos throughput no demuestra descartes. Un contador ausente es «no verificable».

Cruzar descartes con throughput, duración de iteración, VUs, CPU k6 y servidor. Un límite de cuentas/generador censura el ensayo: no demuestra un cuello de botella de la API. Si no aparece incumplimiento, informar la carga máxima ensayada que cumple, sin extrapolar.

## 6. Observabilidad

Datos de k6: latencias oficiales, throughput, errores/checks y descartes. Datos del servidor: exclusivamente observabilidad común. Correlacionar por rango UTC, operación/ruta plantilla e instancia, con reinicios y desfase identificados. Scrapes de 15 s no justifican valores dentro de cada ventana k6 de 10 s; huecos no son cero.

Capturas previstas en *Monolito* y *Base de datos del monolito*: latencia HTTP frente a k6, peticiones, CPU/memoria/GC, Hikari activo/pendiente/adquisición, conexiones/esperas PostgreSQL, bloqueos/consultas y colas/outbox por listener. Registrar trabajo de contexto urbano y duplicados donde haya métricas; si falta instrumentación específica, declararlo, no inventar una serie ni atribuir causalidad a un agregado.

`incidents_creation_total{location_source="MAP"}` contrasta altas confirmadas durante el horizonte, separando calentamiento y SQL precargado; un incremento no es una latencia. Vigilar reinicios de contadores. El vaciado posterior del trabajo asíncrono se registra antes de la siguiente restauración, sin convertirlo en la métrica de recuperación del experimento 3.

Las gráficas serán capturas de Grafana, sin código propio, de la repetición con p95 mediano de cada operación/condición. Pie obligatorio: tablero/panel, UTC exacto, operación/nivel, condición y repetición. Capturas y tablas permanecen pendientes.

## 7. Conclusiones

**Pendientes de campaña.** Se responderá con el primer nivel que incumple sostenidamente la política acordada, el máximo ensayado que cumple todos los SLO en tres repeticiones comparables y su variabilidad. Inicio de degradación respecto a baseline e incumplimiento absoluto de SLO son conclusiones distintas; si faltan políticas/muestras, se dirá «no verificable».

Hipótesis a contrastar, no conclusiones: pool Hikari, PostgreSQL, CPU/GC, generador y trabajo asíncrono de contexto/duplicados. Correlación temporal no demuestra causa. No se propone optimización antes de obtener evidencia.

Límites: una máquina compartida por generador/aplicación, presupuestos de cuentas/muestras, dataset/distribución concretos, coste distinto según rol, estado de consumidores y versión del modelo. No se generaliza a AWS ni a una base de mayor volumen. La versión congelada y los cambios de v2 a v3 se identifican explícitamente.
