# Cualificación320 · 30/12/2026 · NO superada

Refs #238/#370. Run20261230T114821Z-r1, `officialMeasurement=false`.
Intento conservado, no descartado ni transformado en medición oficial.
Se mantienen los seis pilotosv0.2.0 y sus condiciones originales, por separado.
No autoriza nuevas cargas ni las33ejecuciones oficiales: decisión de Nacho pendiente.

## Identidad y resultados

Juanjo confirma SHA9934ae72f2fc80cbfef73350340662218c8049c3,v0.2.1,kit1.1.0,
datasetv2/huella original,protectedFilesIdentical=true,effectiveComposeIdentity=true,
pools/fotos aisladas correctos,restauración/reposo y privacidad superados.
k62CPU/4GiB confirmados en Compose; Docker/WSL unos10GiB. No se regeneran
referencias ni modifican perfiles, cuotas, etiquetas o criterios de aceptación.

| Medida, fase de medida comunicada por Juanjo | Resultado |
|---|---:|
| Llegadas ofrecidas |320/s|
| Peticiones |26677|
| Throughput |222,3083/s|
| p50/p95/p99 |367,497/1136,152/1656,496ms|
| Errores HTTP / fallos funcionales |0/0|
| dropped_iterations |11724;30,53%|
| Presupuesto |InsufficientVUs al alcanzar100VUs|
| SLO de latencias |Incumplidos: límites300/800/1500ms|

Los datos HTTP/identidad proceden del responsable; summary/meta/muestras HTTP
no adjuntos en esta entrega. No se inventan medias de latencia ni ventanas.
30,53%=11724/(26677+11724); no se inventa un SLO de descartes. Una cualificación
no acredita un punto oficial/reproducible de capacidad ni la variabilidad entre3reps.

## CSV contrastado

Original resources-qualify-20261230T114729Z.csv,21499bytes,309filas de datos.
SHA256 `345bf1246964477b4f5093f66fca4543e3c93088e5d0cd9918d11f6444c50e58`.
Ventana de presencia del contenedor k6:11:49:25–11:51:51UTC,24muestras por servicio.
Intervalos:15de6s y8de7s. Es presencia de k6, no delimitación exacta de meseta.
Solo figuran backend,PG,Mailpit,Prometheus,Grafana,postgres_exporter yk6;
no aparecen contenedores adicionales en ese CSV. No informa de procesos del host.

| Servicio | CPU máx. | Media muestral CPU | Muestras≥160% | RAM máx. |
|---|---:|---:|---:|---:|
| Backend |215,71%|161,0508%|19/24|687,3MiB|
| PostgreSQL |49,38%|32,7504%|0/24|137,9MiB|
| k6 |117,96%|74,0038%|0/24|134,3MiB|

100%CPU de Docker representa un núcleo. Medias simples de muestras, no medias
ponderadas por tiempo ni máximos continuos. El muestreo no excluye picos entre
lecturas. Windows:1,3GiB libres antes y1,02GiB después, comunicados por Juanjo;
no hay serie de swap/throttling ni evidencia suficiente de swap sostenido.

## Qué puede afirmarse y qué no

- Hay presión sostenida de CPU del backend en las muestras y latencias mayores
  que los SLO, junto a censura al agotar el presupuesto100VUs.
- No se observa agotamiento de CPU/RAM de k6 en esas muestras; eso no elimina
  la limitación por presupuesto de concurrencia ni descarta picos no capturados.
- No se atribuyen todos los descartes al servidor, ni se declara capacidad máxima
  ni un cuello demostrado en Hikari/PG/GC. Tampoco se ignora el intento fallido.
- No estimar VUs necesarios usando p50/p95 como si fueran latencia media. Hace
  falta la media y ventanas/ocupación, además del margen y condiciones del host.

## Diagnóstico histórico recibido y contrastado

Doce originales conservados (9JSON Prometheus y3capturas de runtime/cgroup/WSL).
Las9respuestas Prometheus tienen status=success; solo se resumen sus series,
sin reinterpretar una serie ausente como cero. Windows procede del comunicado
del responsable, no de un fichero adicional de estos12.

- Backend process_cpu_usage: siete muestras consecutivas de0,9916667–0,9996667,
  11:50:30–11:52:00UTC. Esta razón normalizada no se equipara directamente al
  porcentaje Docker por núcleo. Cuota efectiva confirmada:cpu.max200000/100000,
  NanoCpus2000000000,RAM2147483648bytes.
- HikariPool-1:max10,activas hasta10; ocho muestras de61–83pendientes,
  11:50:15–11:52:00. Pendientes0 a11:52:15. «Activas» son conexiones prestadas
  a la aplicación, no necesariamente SQL ejecutándose en PostgreSQL.
- Adquisición media móvil:max0,492606966s (492,607ms), frente a orden0,2ms
  previo; es una razón de rates, no p95 de adquisición ni la media exacta de
  toda la fase. CPU/cola coinciden temporalmente, sin establecer dirección causal.
- Heap:max288013120bytes=274,671MiB. Única serie GC exportada:G1YoungGeneration,
  endofminorGC; rate de pausas máx.0,02331318s/s. No es duración máxima de una
  pausa individual, ni acredita todas las clases de GC. Uptime monotónico en
  sus21muestras,21,983→321,956s; sin reinicio observado en esa ventana.
- pg_stat_activity_count:urbanpulse_bench=0 en29muestras;urbanpulse tiene1–2
  activas. No significa ausencia de SQL de la carga: muestreo/estado de sesión
  y conexiones prestadas de Hikari son observaciones diferentes. No se afirma
  que la aplicación apuntara a otra BD sin comprobar su meta/configuración.
- Cgroup posterior:nr_periods5240,nr_throttled1346,throttled_usec450713501,
  sin eventos OOM y memory.swap.current0. Contadores acumulados, sin baseline
  alineado: no se calcula un porcentaje de throttling propio del ensayo.
- WSL captura12:14:08UTC:9946MiBtotales,7629disponibles,swap0 de3072MiB.
  No contiene vmstat. Windows comunicado:1020MBdisponibles,paginación1894MB,
  pico4050MB,62PagesInputPersec. Son datos posteriores, no una serie durante carga.

La evidencia refuerza presión CPU y saturación de conexiones prestadas/cola
Hikari, junto a censura100VUs. El pool puede ser limitación o consecuencia de
CPU/tiempo reteniendo conexiones/consultas; no hay causa raíz única demostrada.
No se amplía Hikari ni se optimiza la aplicación congelada para hacer pasar
la prueba. Latencia media/fases/VUs del summary/meta siguen sin adjuntarse.

### Decisión de protocolo pendiente

## Meta y summary originales recibidos

Identidad contrastada en meta:SHA9934ae72f2fc80cbfef73350340662218c8049c3,
tagv0.2.1,dirty=false,kit1.1.0,SLO2026-12-08,v2/N10000/semilla42/fecha2026-11-01,
huella original. Backend/PG2CPU/2GiB,k62CPU/4GiB;10operadores compartidos,
preAllocatedVUs50/maxVUs100. Se registra la caja geográfica del manifiesto;
no se presupone que cualquier otro piloto con «mapa» use filtros/caja idénticos.

- meta.startedAt11:48:48.332Z yendedAt11:52:00.040Z abarcan el runner, no la
  meseta exacta. summary.state.testRunDurationMs=156240,201409. Sin muestras
  crudas/log de inicio de k6 no se fija un segundo absoluto exacto de cada fase.
- Plan del tag: warmup1VU con pacing1s,t0–30s; margen de gracia hasta35s;
  capacity_0_measure a320/s,t35–155s,gracia final≤5s. No hay rampas en este perfil.
- Contadores:26717HTTPtotales=10setup+30warmup+26677medida. Iteraciones26707
  (no cuentan logins). Los11724descartes pertenecen a capacity_0_measure.
  El rate170,7435/s de ese contador usa duración global de k6; para la meseta
  declarada120s corresponde26677/120=222,3083/s. No mezclar denominadores.
- Media HTTP **de medida**428,313639ms,min5,421373,max3903,478166;count26677.
  p50/p95/p99 ylos3umbrales fallidos coinciden con lo comunicado. HTTPerrorrate0
  ychecksrate1. En http_req_failed,values.fails cuenta observaciones booleanas
  false, no solicitudes erróneas: usar rate0, no interpretar26677como errores.
- vus:min0,max100,valorfinal97;vus_max:min50,max100. Son extremos de gauges,
  no duración al máximo ni ocupación media. iteration_duration.avg432,982618ms
  es global (incluye warmup), no la media exclusiva de medida.
- Tendencias HTTPglobales:waiting.avg418,191342ms,blocked.avg0,022250ms,
  receiving.avg9,470027ms. No son submétricas separadas por fase. Se observa
  receiving.min=-6,882886ms, anomalía temporal a comunicar al dueño del kit;
  no se corrige el original ni se inventa una explicación o se descarta el ensayo.

Como comprobación orientativa,320×0,428314≈137,06solicitudes en vuelo si esa
media se mantuviese;throughputreal×media≈95,22. Es coherente con censura100VUs,
pero NO propone140VUs como presupuesto válido: falta overhead,distribución,
estado estacionario yla latencia puede aumentar al subir concurrencia. No
sustituye una cualificación ni autoriza cambiar el protocolo. Los datos de
Hikari/CPU refuerzan la evidencia, sin establecer una causa raíz única.

Primero conservar originales y recopilar diagnóstico de solo lectura (guía
diagnostico-cualificacion.md): Prometheus histórico,Hikari,GC,CPU y estado del
host/cgroup. Alinear con fases desde meta/summary; serie ausente=no medida.
Decisión posterior, 30/12: [Nacho](https://github.com/josejavigb/urbanpulse-/pull/370#issuecomment-8225540877)
y Juanjo autorizan las oficiales sin repetir cualificación ni modificar cuotas,
Hikari, maxVUs, perfiles o aplicación. Se informa la censura por concurrencia
junto a latencias, tasa ofrecida/real y descartes. Este intento sigue fallido y
preliminar: no se convierte en repetición oficial ni prueba capacidad máxima.
