---
estado: aprobada
modulo: search
rf: [RF03, RF08]
autor: Juanjo
fecha: 2026-12-30
---

# 018 · Campaña de capacidad desatendida en Windows

Refs #238/#370. Es una ampliación de operación solicitada por Juanjo, no otro
experimento ni un cambio del kit. **Spec y plan aprobados por Juanjo en esta
conversación, incluidas las guardas de memoria y los límites de reanudación.**
No se abre otra PR de preparación.

## Objetivo

Ejecutar las once configuraciones de Exp2, con tres repeticiones cada una, sin
intervención entre tandas correctas. Automatizar las comprobaciones y evidencias
de la guía aprobada, detener las cargas ante fallos de infraestructura y reanudar
solo trabajo cuya integridad pueda demostrarse.

## Alcance e invariantes

- Referencia exclusiva v0.2.1, SHA
  `9934ae72f2fc80cbfef73350340662218c8049c3`, kit 1.1.0, HS256,
  SLO `2026-12-08`, dataset v2 de 10.000 incidencias, semilla 42,
  fecha 2026-11-01 y huella
  `8ff0b4faa780df8c8d20f4352dfca22554bcc95ce55494033173d5ca2dee180f`.
- Código del orquestador en un worktree de herramientas distinto del congelado.
  No copiarlo dentro de este ni aplicar commits sobre la etiqueta. No editar
  aplicación, frontend, kit, runner, perfiles, Compose congelado ni dataset.
- Reutilizar overlays locales de recursos/fotografías, referencia v2, pools de
  José, proyecto Docker existente y volumen `urbanpulse_exp2_v020_photos`.
- Invocar el `run.sh` original **una vez por tanda, con tres repeticiones**.
  El runner conserva restauración, calentamiento, autenticación, reposo previo,
  numeración, runId y escritura de meta/summary/samples. Nada de otro ejecutor k6.
- Generar únicamente las entradas locales ignoradas `operations.json` y
  `samples.json` mediante `capacity-config.mjs` de la referencia congelada.
- Mantener los seis pilotos y la cualificación fallida separados. No modificar
  ningún resultado previo, ni repetir un SLO incumplido buscando un resultado mejor.
- Sin dependencias nuevas: Node 22, Git Bash, Docker Desktop, PowerShell 5.1 y
  WSL2 ya disponibles. El modo de simulación usa procesos y datos ficticios,
  nunca arranca Docker, restaura bases ni hace peticiones de carga.

## Matriz y orden

Tres repeticiones por fila. El número 33 expresa ejecuciones completas esperadas,
no obliga a borrar o esconder un intento interrumpido por infraestructura.

| Orden | Perfil congelado | Carga | Presupuesto |
|---|---|---|---|
| 1 | create-closed | 10/25/50 VUs | hasta 50 cuentas distintas |
| 2–4 | create-fixed, create-fixed-20, create-fixed-40 | 10/20/40 por segundo | 50 VUs/cuentas |
| 5 | create-ramping | 10/20/40 por segundo | 50 VUs/cuentas |
| 6 | map-closed | 10/25/50/100 VUs | diez cuentas compartidas |
| 7–10 | map-fixed-40, -80, -160, -320 | 40/80/160/320 por segundo | 50 preasignados, máximo 100 VUs |
| 11 | map-ramping | 40/80/160/320 por segundo | 50 preasignados, máximo 100 VUs |

Las fijas conservan su condición común por operación; el perfil/tasa y los runId
distinguen las tandas. No cambiar `condition` ni renombrar r1/r2/r3 para reanudar.
Condiciones y perfiles son exactamente los de #370, no nuevas variantes.

## Contrato de la herramienta

CLI implementada en #435; la guía de instalación y ejecución está en
`scripts/performance/block2/campaign/README.md`. Revisión de código y preflight
Windows se acreditan por separado antes de empezar las cargas:

```bash
node scripts/performance/block2/campaign/cli.mjs preflight \
  --baseline 'C:/ruta/worktree-v020' --worktree 'C:/ruta/urbanpulse-exp2-v021' \
  --archive 'E:/UrbanPulse-exp2-v021-auto'

# Requiere EXP2_CENSORED_PROTOCOL_ACCEPTED=yes, como la guía vigente.
node scripts/performance/block2/campaign/cli.mjs run \
  --baseline 'C:/ruta/worktree-v020' --worktree 'C:/ruta/urbanpulse-exp2-v021' \
  --archive 'E:/UrbanPulse-exp2-v021-auto'

node scripts/performance/block2/campaign/cli.mjs resume \
  --baseline 'C:/ruta/worktree-v020' --worktree 'C:/ruta/urbanpulse-exp2-v021' \
  --archive 'E:/UrbanPulse-exp2-v021-auto'
```

`preflight` es de lectura salvo su informe saneado. `run` crea un manifiesto de
campaña y bloqueo exclusivo; rechaza un estado ya existente. `resume` exige ese
mismo manifiesto y valida hashes, rutas y configuración antes de continuar.
Rutas Windows con espacios se pasan como argumentos, sin concatenarlas en shell.
No se ejecuta código descargado ni se hace `eval` o `source .env`.

## Preflight y comprobaciones por tanda

1. Identidad Git/tag/kit, árbol congelado limpio y archivos protegidos iguales
   a v0.2.0 mediante `reference.mjs`. Comprobar que la herramienta es externa.
2. Docker/Compose, Node, Git Bash, PowerShell y WSL2 responden. No hay otra carga
   k6 ni otra instancia del orquestador. No arrancar ni detener servicios ajenos.
3. Entorno efectivo equivalente al del worktree v0.2.0 con `compose-live`, sin
   volcar Compose/inspect completos. Recuperar JWT_SECRET en memoria, sin logs.
   Rechazar RS256, perfiles ajenos, sobrescrituras y backend apuntando a otra BD.
4. Cuotas efectivas acordadas: backend/PG 2 CPU y 2 GiB; k6 2 CPU y 4 GiB;
   recursos de observabilidad de la guía; VM WSL2 aproximadamente 10 GiB y 8 CPU.
   Verificar también el contenedor temporal real de k6 cuando exista, no solo YAML.
5. Volumen exclusivo con etiqueta `urbanpulse.purpose=exp2-v020` y montaje real
   correcto; hashes originales de ambos pools; `verify` y huella de la referencia
   v2 antes de cada tanda. Nunca llamar `generate`, limpiar fotos o borrar volúmenes.
6. Prometheus preparado, series obligatorias disponibles y recientes. Disco
   disponible inicialmente de al menos 10 GiB en el volumen de trabajo y 20 GiB
   en E:, como la guía. Comprobar de nuevo antes de cada tanda y del archivo.
7. El runner sigue gestionando el reposo previo a cada repetición. Al terminar
   cada tanda, ejecutar el mismo `idle.mjs --since ... --timeout 300` antes del
   recuento final y de continuar. No desactivar consumidores ni borrar publicaciones.

## Monitorización y reglas de parada

Desde antes de invocar el runner hasta después del reposo final:

- Capturar Docker stats cada cinco segundos y estado del host/WSL cada diez.
  Guardar tiempos UTC, CPU, memoria usada/límite, PID count y cuotas; nombres
  limitados a los servicios del proyecto. Ningún volcado general del ordenador.
- Conservar eventos OOM de Docker y cambios de identidad/estado de contenedores,
  pues k6 se elimina con `--rm`. No depender de inspeccionarlo después de salir.
- Capturar memoria Windows/WSL, swap y actividad de paginación. Memoria disponible
  baja, swap ocupado o un pico de CPU aislado no acreditan por sí solos causa raíz.
- Guardas operativas aprobadas expresamente por Juanjo con esta spec:
  memoria disponible Windows o WSL inferior a 512 MiB durante 60 segundos, o el
  mismo contenedor usando al menos el 95 % de su límite de RAM durante 60 segundos.
  Exigir muestras válidas, consecutivas y sin huecos; medir segundos, no contar
  muestras. No aplicar el contador de un contenedor a otro tras un reinicio.
- Un OOM nuevo, fallo de Docker, caída inesperada de servicio durante la carga,
  fallo de monitorización persistente o de archivo detiene la campaña. Una
  recreación del backend ordenada por el runner durante restore no es una caída.
- Una muestra fallida se registra; tres fallos consecutivos o un hueco superior
  a 30 segundos detienen la campaña. Comandos con timeout para que un Docker o
  PowerShell bloqueado no deje ejecutar cargas sin vigilancia.
- Guardar CPU elevada, throttling, Hikari pendiente, dropped_iterations,
  Insufficient VUs y SLO incumplidos. **No son una orden automática de repetir,
  optimizar o descartar la tanda.** No introducir otra guarda de CPU ni otro SLO.
- Ante aborto, detener solo el contenedor k6 identificado como propio de esa
  invocación y el árbol del proceso runner lanzado por la herramienta. No parar
  todo Docker, PostgreSQL, WSL ni otros procesos. Conservar evidencia parcial.

Las guardas son seguridad operativa y deben quedar en el manifiesto/hash de
campaña; no convierten un SLO rojo en fallo técnico. No se cambian al reanudar.

## Evidencias y validación posterior

- Registrar exactamente los tres nuevos runId de la tanda, sus meta completos,
  perfiles/manifiesto, versiones, tiempos y salida del runner. No incorporar por
  coincidencia de condición las tasas anteriores o intentos históricos.
- Reutilizar `smoke --setup-only`, privacidad y normalización de resultados del
  kit/block2 congelados. Exit 99 de k6 por umbrales sigue siendo válido como ya
  permite run.sh. Otro exit del runner, setup fallido o meta sin endedAt detiene.
- No exigir SLO=true ni dropped_iterations=0 para marcar una ejecución completa.
  Requerir evidencia de los escenarios declarados y contabilizar también los
  descartes de escenarios sin respuestas; no fabricar percentiles ni ceros.
- Exportar `query_range` de Prometheus, con paso de 15 s, desde antes del inicio
  hasta después del reposo: CPU/uptime/heap, GC, Hikari activo/máximo/pendientes/
  adquisición, PostgreSQL y colas/outbox disponibles. Fijar consultas sin datos
  personales. Guardar consulta, rango UTC, respuesta y cobertura por serie.
- CPU, heap y Hikari del backend y disponibilidad son obligatorios durante la
  vida de cada contenedor k6. Falta de respuesta/API, serie obligatoria ausente
  o huecos superiores a 30 s impiden certificar la tanda. Métricas opcionales
  ausentes (p. ej. ningún evento GC) se anotan como no disponibles, nunca cero.
  La ventana Docker incluye arranque/setup: no sustituye fases/escenarios de k6.
- Contar TODAS las altas 201 de cada gzip original con `count-created.mjs`.
  r1/r2: final derivado = 10.000 + 201, sin presentarlo como observación SQL.
  Tras el reposo de r3, leer incidents y duplicate_candidates; contrastar el
  primero con 10.000 + 201. Candidatos solo r3, como José acordó. Discordancia:
  detener y conservar, sin borrar fallos ni alterar los resultados.
- Ejecutar la privacidad del kit sobre los originales. Esta utilidad recorre
  summary/samples, **no certifica logs/CSV/Prometheus**: construir esos archivos
  con campos permitidos y comprobar sus textos por separado, sin hacer públicas
  posibles coincidencias sensibles. Nada de .env, claves, URLs firmadas o backups.
- Copiar cada tanda a un destino nuevo bajo E:, generar/verificar SHA256SUMS
  con rutas relativas y dejar originales. No archivar toda una condición con
  repeticiones de otra tasa. Un archivo a medias no es un checkpoint completo.
- Informe de ejecución con las once tandas, 33 runId y resultados/censura, sin
  afirmar automáticamente capacidad sostenible o causa raíz.

## Reanudación y conservación

Estado por tanda: pendiente → ejecutando → validando → archivando → completada.
Fallo: detenida, con motivo y referencias a todos los intentos. Checkpoint y
manifiesto se escriben de forma atómica; bloqueo exclusivo y hashes de la propia
herramienta, política, perfiles, pools y evidencias impiden continuar otra campaña.

`resume` omite únicamente tandas completadas con archivo íntegro y verificado.
Si las tres repeticiones ya terminaron y la evidencia original está completa,
puede finalizar validación/archivo sin lanzar carga otra vez. Si faltan muestras
históricas, no se reconstruyen con una consulta actual ni se certifican como válidas.

**Límite del runner congelado:** no tiene start-repetition ni permite continuar
en r2/r3. Si una interrupción dejó solo una o dos repeticiones completas, el
orquestador se detiene para revisar el caso. No llama `run.sh 1`, reescribe meta,
renumera runId, descarta repeticiones válidas ni reinicia toda la tanda en silencio.
El comienzo puede ser desatendido; esta recuperación excepcional no se promete
automática. No requiere intervención entre tandas correctas.

## Criterios de aceptación y pruebas

1. Dada la referencia correcta, al simular una campaña correcta se invoca once
   veces el runner original con tres repeticiones y los perfiles/condiciones
   exactos; nunca otro ejecutor ni cambios de los archivos protegidos.
2. Dada una identidad, pool, volumen o cuota diferente, preflight y resume
   fallan antes de cualquier build, restore o carga.
3. Dadas latencias rojas, descartes o VUs agotados, una evidencia completa se
   conserva y se continúa; setup fallido, OOM o memoria sostenida detienen.
4. Dado un fallo de monitor/Prometheus o evidencia incompleta, no se marca
   completa la tanda ni se inicia la siguiente; un dato ausente no se vuelve cero.
5. Dadas tres repeticiones de altas, se cuentan sus originales; SQL y candidatos
   se leen solo al final de r3 en reposo y cualquier discordancia detiene.
6. Dado un fallo de archivo o cierre inesperado, ningún original se borra y
   resume valida hashes, no repite tandas completas y no fabrica repeticiones.
7. Dadas rutas con espacios, CRLF y Windows PowerShell 5.1, los argumentos se
   transmiten sin expansión de shell; no se imprimen ni archivan secretos.
8. Dado un aborto durante la carga, solo se detienen los procesos/contenedores
   propios; no se tocan otros experimentos, volúmenes ni etiquetas.

## Eventos, datos e impacto en otros módulos

No eventos de dominio, endpoints, migraciones, OpenAPI ni cambios de backend/
frontend. Solo archivos propios en block2, esta spec/plan y guía. Se consume el
kit de Nacho y la referencia/pool de José sin modificarlos. Revisión de operación
por Nacho; no se da por aceptada esta ampliación por aprobar #370 anteriormente.

## Supuestos y aprobación

- `[CONFIRMADO]` Juanjo solicita automatizar el protocolo y conservar SLO rojos/
  censura como resultados, sin cambiar la referencia ni el runner.
- `[CONFIRMADO]` Nacho autorizó las oficiales sin repetir cualificación en #370.
- `[CONFIRMADO]` run.sh conserva r1/r2/r3 por tanda; no ofrece reanudación parcial.
- `[CONFIRMADO]` Juanjo aprueba las guardas operativas y el límite de recuperación
  parcial, junto con esta spec y el plan. No son decisiones arquitectónicas nuevas.

No ejecutar cargas desde este entorno. El ensayo técnico
posterior será solo de control/evidencias, con dobles de procesos, sin otro piloto.
