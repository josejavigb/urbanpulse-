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

## Siguiente decisión

Primero conservar originales y recopilar diagnóstico de solo lectura (guía
diagnostico-cualificacion.md): Prometheus histórico,Hikari,GC,CPU y estado del
host/cgroup. Alinear con fases desde meta/summary; serie ausente=no medida.
Nacho debe confirmar si procede repetir una cualificación con mismas condiciones
tras revisar el host, o acordar un cambio documentado de VUs/protocolo. No se
realiza ninguna de las dos acciones automáticamente ni se cambia el tag.
