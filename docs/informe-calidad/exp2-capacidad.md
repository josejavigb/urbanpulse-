# Experimento 2 · Capacidad

**Actualización oficial01/01/2027:** intento3 completo,33ejecuciones y63niveles
contrastados. [Análisis, integridad, tablas y conclusiones](resultados/exp2-attempt3-analisis.md).
Las referencias «pendiente/sin resultados» en la planificación histórica de abajo
describen el estado anterior a recibir la campaña; no son el estado actual.
Altas50/s cerrado y40/s abierto cumplen; mapa fijo160/s cumple sin pérdidas,
fijo320/s queda censurado y creciente320/s cumple bajo su calentamiento.
No se afirma capacidad máxima. Pendientes revisión, disposición de intentos
interrumpidos y capturas de entrega; no nuevas cargas.

**30/12, cualificación previa fallida:** run20261230T114821Z-r1 sobrev0.2.1,
320/s ofrecidas,222,3083/s realizadas,11724descartes(30,53%),100VUs agotados y
latencias fuera de SLO. No oficial ni capacidad máxima. CSV contrastado y
análisis en [evidencia preliminar](../specs/search/009-capacidad-picos/campaign-v021/qualification-20261230.md).
En ese momento las tablas oficiales permanecían sin resultados. Nacho (30/12) y Juanjo autorizaron
continuar sin repetir cualificación ni cambiar aplicación/cuotas/perfiles/VUs.
Los niveles con descartes o VUs agotados se informarán como censurados, sin
atribuir todos los descartes al servidor ni declarar capacidad máxima.

Diagnóstico histórico añadido: CPU backend≈99,17–99,97%normalizado en7muestras,
Hikari10/10 y61–83esperando en8muestras,adquisición media móvil hasta492,607ms;
cola0 a11:52:15UTC. Heap274,671MiB yrate deGCyoung≤0,023313s/s en la serie
exportada. Cgroup/WSL/Windows posteriores no reconstruyen throttling/swap del
ensayo. Son observaciones preliminares, sin causa raíz única ni capacidad máxima.

**Responsable:** Juanjo · **Issues:** #238 (campaña), #182/#184 (preparación), #240 (informe) · **Estado:** campaña oficial completada y analizada en #449 sobre v0.2.1, SHA9934ae72f2fc80cbfef73350340662218c8049c3, kit1.1.0 y matriz aprobada por Nacho en #414. Treinta y tres ejecuciones, once configuraciones y tres repeticiones por configuración. Pendientes revisión del informe, disposición definitiva de los intentos interrumpidos y capturas Grafana. Seis pilotos v0.2.0 preliminares conservados.

La automatización externa de las33ejecuciones está en [#435](https://github.com/josejavigb/urbanpulse-/pull/435).
Juanjo confirma el preflight del código7ff6590e en su Windows/Git Bash y
Compose5.1.1: seis servicios existentes arrancados, espera60s y resultado
«Preflight correcto. No se han ejecutado cargas». No es una medición ni otra
cualificación; la revisión de Nacho se obtuvo antes del intento3 oficial. El código
congelado, los perfiles y el tratamiento de la censura no cambian.

Sigue la [plantilla común](plantilla-experimento.md), el [README](README.md), el [DD-007](../design-docs/DD-007-observabilidad-sli-slo.md) y [search/010](../specs/search/010-adaptacion-analisis/informe-template.md). Las pruebas de integración previas de #340 no son resultados oficiales ni rellenan las tablas de este informe.

## 1. Pregunta

¿Con cuántos usuarios, o con qué tasa de llegada fija y creciente, deja la API de cumplir sus SLO? Se distinguirán carga ofrecida, carga realmente atendida y limitación del generador. No se buscará un máximo físico por extrapolación.

Operaciones independientes: `incident_map` (`GET /api/v1/search/map-incidents`, OPERATOR) y `create_incident` (`POST /api/v1/incidents`, CITIZEN). No se mezclan las latencias de ambas ni se consulta el detalle por cada punto. El pico mixto corresponde al experimento 3 de Javier.

Los umbrales proceden de `scripts/performance/kit/slo.mjs` (versión `2026-12-08`): para ambas operaciones p50 < 300 ms, p95 < 800 ms, p99 < 1500 ms; error HTTP < 1 % fuera de la línea base. El kit conjunto1.1.0 incorpora #373/#380/#414; los SLO de ambas operaciones no cambian frente a kit1.0.0/v0.2.0. Aplicación, dataset y configuración versionada iguales, comprobadas sobre main95200f5e. Identidad efectiva acreditada por Juanjo en la cualificación; comprobarla antes de las tandas. Los fallos de checks se informan aparte; un 4xx inesperado no es éxito funcional aunque no cuente como error HTTP. No se inventa un SLO de descartes.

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
| Código y entorno | Tag/SHA limpio y máquina del responsable | v0.2.1/9934ae72; aplicación idéntica a0caed20e/v0.2.0; Windows/WSL2 i7-9700/16GB, cuotas en guía |
| Dataset | Tamaño, semilla, fecha, versión, Flyway, huella y verified_at | v2/N10000/42/2026-11-01; conservar referencia existente y comprobar huella |
| Carga | Una operación por configuración, tres repeticiones | Altas10/20/40 y cerrado10/25/50; mapa abierto40/80/160/320; cerrado10/25/50/100 y preasignados50/máximo100 con diez cuentas compartidas aprobados |
| Duraciones y pacing | JSON versionados, ≤50min | Mesetas120s, rampas15s, warmup30s, grace5s; cerrado pacing1s |
| Análisis de degradación | Confirmado por Nacho28/12 | K=3ventanas completas10s,≥100muestras,p95>2×referencia local,confirmación2/3 |
| SLO | No editar durante campaña |2026-12-08; kit1.1.0, SHA9934ae72 |
| Muestras de altas | José; huellas/particiones originales |43750 para cerrado/creciente y10000 para fijas; distribución sintética aceptada como limitación |

Generar `operations.json` desde el perfil: registra niveles, duraciones y huella de muestras. Dimensionar los VUs con la duración de iteración de exp1, incluido pacing, y la tasa prevista. Comprobar cuentas, muestras y recursos antes de fijar las tasas.

### Cuentas y datos de escritura

El datasetv2 habilita50ciudadanos y10operadores. La hotfix de v0.2.1 mantiene
altas con cuentas distintas y permite compartir las diez de mapa entre másVUs.
El manifiesto registra presupuestoVU/cuentas/compartición. El token es sin
estado; no se crean operadores ni se modifica la referencia para conseguirlo.
Los límites del generador no son capacidad del servidor.

El pool contiene `id`, `categoryId`, `latitude`, `longitude`, con puntos e identificadores únicos y hashes contrastados. José documentó categorías, proximidad y candidatos previstos; Nacho aceptó los círculos sintéticos como limitación de carga. No certifican cobertura municipal real ni distribución real de reportes. Títulos distintos no evitan candidatos; sus previsiones no son porcentajes medidos.

`validateSamples` comprueba estructura/unicidad, **no representatividad**. Conservar
procedencia/orden/hashes del pool de José; no crear otro ni regenerarlo desde
develop. Particiones disjuntas por escenario, incluido warmup/grace; agotarlas
invalida la repetición. Distribución sintética/distritos circulares son límites
aceptados; duplicados esperados no son resultados medidos.

### Versión de datos y reportes

La campaña oficial se traslada a v0.2.1 por acuerdo Nacho/Juanjo, manteniendo
scriptVersion2 y la referencia v0.2.0 existente, sin regeneración. Huella:
`8ff0b4faa780df8c8d20f4352dfca22554bcc95ce55494033173d5ca2dee180f`.
Los seis pilotos conservan tag0caed20e, kit1.0.0 y cuotas/metadatos originales;
no son repeticiones oficialesv021. Solo cambian scripts/kit, no aplicación ni
configuración medida. Verificar identidad Git, Compose efectivo y meta con
reference.mjs; ambas identidades acreditadas por Juanjo en el intento preliminar.

### Fases y suficiencia de evidencia

Separar calentamiento (predeterminado: 30 s, 1 VU), rampas y mesetas, con pacing explícito y gracefulStop entre escenarios. Solo las mesetas (`stable=true`) cuentan como capacidad sostenida.

Exigir ventanas de **10 s**, **100 muestras** y `complete=true`, además de K ventanas consecutivas predeclaradas. El PDF original del profesor (experimento 2 y pautas finales) respalda los tres ejecutores y deja 10/25/50/100 VUs como orientación ajustable. No se afirma haber medido niveles que exceden cuentas. Si faltan muestras, informar «no verificable»; alargar la meseta no aumenta muestras por ventana. No interpolar desde Prometheus ni sustituir evidencia temporal por un summary global.

## 3. Cómo reproducirlo

Seguir la [guía Windows v0.2.1](../specs/search/009-capacidad-picos/campaign-v021/README.md)
con el protocolo autorizado por Nacho y Juanjo, sin repetir cualificación. No ejecutar
los comandos de la propuesta anteriorv020 ni regenerar la referencia existente.

```bash
node scripts/performance/block2/reference.mjs git v0.2.1
node scripts/volume-data/volume.mjs verify urbanpulse_ref_10000
# La guía fija exports, volumen aislado, huellas, perfil, condición y monitor.
# No arrancar directamente el backend contra otra base ni otro volumen.
# <grupo> contiene solo las tres repeticiones comparables del mismo perfil/nivel:
node scripts/performance/kit/report.mjs <grupo> > docs/informe-calidad/resultados/exp2-<condicion>-<nivel>.md
```

Elegir mapa o altas, mantener tres repeticiones por invocación del runner y
conservar configuración/credenciales existentes sin publicarlas. Las tablas
oficiales no se rellenan con la cualificación ni los seis pilotos.

En llegada fija, agrupar las tres repeticiones de **cada tasa** para `report.mjs`, sin editar runId ni meta. Solo varía `profile.rate`; cambiar duración, presupuesto, dataset o máquina exige otra campaña. En rampas, usar summaries de escenarios estables para comparar niveles.

El runner restaura la referencia y comprueba configuración, autenticación y reposo ANTES de cada operación; no tiene espera posterior ni hook SQL entre repeticiones. La guía aplica el método acordado de altas201 para r1/r2 y SQL tras reposo solo de r3, sin afirmar SQL o drenaje posterior de las anteriores. Si falla, invalidar el ensayo. Mantener constantes consumidores, fuentes y SMTP; registrar SHA limpio, versiones, huella, recursos, cuentas y repetición en meta.

Para cada nivel estable se usan el escenario y duración declarados en su meta, nunca el summary global de varias cargas:

```bash
node scripts/performance/kit/windows.mjs <run>/<operacion>/samples.json.gz --window 10 --min-samples 100
node scripts/performance/block2/kit-results-cli.mjs run --operation <operacion> --scenario <escenario> --meta <run>/meta.json --summary <run>/<operacion>/summary.json
node scripts/performance/block2/kit-results-cli.mjs capacity --operation <operacion> --input niveles.json
node scripts/performance/kit/privacy.mjs "scripts/performance/results/exp2-capacity/$CONDICION"
```

`niveles.json` enlaza carga y artefactos por repetición/escenario según [ANALYSIS.md](../../scripts/performance/block2/ANALYSIS.md). Las CLI solo analizan archivos; no ejecutan HTTP ni reconstruyen descartes desde errores.

Publicar la tabla común y el análisis por escenario/nivel como salidas distintas. Comparar mediana/rango de la misma métrica y nivel; no fusionar percentiles. Las tablas oficiales recibidas están en [resultados/exp2-attempt3-levels.md](resultados/exp2-attempt3-levels.md); el procedimiento anterior se conserva para reproducibilidad, no como solicitud de nuevas ejecuciones.

## 4. Resultados

Seis pilotos preliminares ejecutados por el responsable: mapa fijo/creciente
del 19/12 y altas fijo/cerrado/creciente y mapa exploratorio del 27/12.
[Balance y procedencia de los seis](../specs/search/009-capacidad-picos/campaign-v020/pilot-20261227.md).
Los CSV aportados se han contrastado; los resultados HTTP están comunicados,
sin summary/meta/muestras HTTP adjuntos. No se incorporan a tablas oficiales
ni sustituyen tres repeticiones comparables. Los picos del generador y la
censura del mapa se conservan; no se declara capacidad máxima.

**Resultados oficiales del intento3:** [análisis contrastado](resultados/exp2-attempt3-analisis.md),
[tabla de21combinaciones perfil/nivel](resultados/exp2-attempt3-levels.md) y
[63filas por repetición](resultados/exp2-attempt3-levels.csv). Se acreditan altas
50/s con50VUs y pacing1s,40/s abiertas y mapa fijo160/s sin pérdidas en3/3.
El mapa fijo320/s presenta descartes y censura100VUs; el creciente320/s cumple
en su historia de carga. No se equiparan ambos perfiles ni se afirma capacidad
máxima. La cualificación fallida y los seis pilotos permanecen preliminares.

## 5. Variabilidad y `dropped_iterations`

Por nivel: N, tasa ofrecida/atendida, p50/p95/p99, errores HTTP, checks, descartes e interrumpidas. Presentar mediana y mínimo–máximo de tres repeticiones comparables, sin promediar percentiles. Excluir ensayos inválidos con su motivo; nunca sustituirlos por cero.

En modelo abierto, los descartes son iteraciones **no iniciadas**, sin respuesta HTTP. Usar descartadas / (iniciadas + descartadas) cuando existan ambos contadores; tasa×tiempo es solo la carga teórica. En cerrado, menos throughput no demuestra descartes. Un contador ausente es «no verificable».

Cruzar descartes con throughput, duración de iteración, VUs, CPU k6 y servidor. Un límite de cuentas/generador censura el ensayo: no demuestra un cuello de botella de la API. Si no aparece incumplimiento, informar la carga máxima ensayada que cumple, sin extrapolar.

## 6. Observabilidad

Datos de k6: latencias oficiales, throughput, errores/checks y descartes. Datos del servidor: exclusivamente observabilidad común. Correlacionar por rango UTC, operación/ruta plantilla e instancia, con reinicios y desfase identificados. Scrapes de 15 s no justifican valores dentro de cada ventana k6 de 10 s; huecos no son cero.

Capturas previstas en *Monolito* y *Base de datos del monolito*: latencia HTTP frente a k6, peticiones, CPU/memoria/GC, Hikari activo/pendiente/adquisición, conexiones/esperas PostgreSQL, bloqueos/consultas y colas/outbox por listener. Registrar trabajo de contexto urbano y duplicados donde haya métricas; si falta instrumentación específica, declararlo, no inventar una serie ni atribuir causalidad a un agregado.

`incidents_creation_total{location_source="MAP"}` ayuda a contrastar altas durante el horizonte, separando calentamiento y SQL precargado; un incremento no es una latencia ni sustituye un recuento SQL si hay resultados inciertos. Vigilar reinicios de contadores. El vaciado posterior del trabajo asíncrono no es una métrica de recuperación del experimento 3; su captura antes de cada restauración requiere resolver la limitación del runner señalada en la guía.

Las gráficas serán capturas de Grafana, sin código propio, de la repetición con p95 mediano de cada operación/condición. Pie obligatorio: tablero/panel, UTC exacto, operación/nivel, condición y repetición. Las tablas están contrastadas; las capturas siguen pendientes. No se sustituyen por figuras sintéticas ni se repiten cargas para obtenerlas: usar el intervalo histórico conservado.

## 7. Conclusiones

**Campaña completada:** las conclusiones y sus límites están en
[el análisis oficial](resultados/exp2-attempt3-analisis.md). Todos los niveles
cumplen SLO de las solicitudes realizadas; eso no demuestra atender320/s fijas
sin pérdidas. La evidencia de CPU/Hikari y la censura por concurrencia no permiten
una causa raíz única. El inicio temporal de degradación por ventanas no se
reconstruye desde percentiles agregados si falta el artefacto correspondiente.

Hipótesis a contrastar, no conclusiones: pool Hikari, PostgreSQL, CPU/GC, generador y trabajo asíncrono de contexto/duplicados. Correlación temporal no demuestra causa. No se propone optimización antes de obtener evidencia.

Límites: una máquina compartida por generador/aplicación, presupuestos de cuentas/muestras, dataset/distribución concretos, coste distinto según rol, estado de consumidores y versión del modelo. No se generaliza a AWS ni a una base de mayor volumen. La versión congelada y los cambios de v2 a v3 se identifican explícitamente.
