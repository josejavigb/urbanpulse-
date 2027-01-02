# Plan aprobado · 018 · Campaña de capacidad desatendida

Spec: [spec.md](spec.md), ampliación de #238/#370. **Aprobado por Juanjo,
incluidas las guardas de memoria y la reanudación limitada.** Rama propia desde develop,
herramientas fuera de los worktrees congelados. Sin PR adicional de preparación.

## 1. Contrato puro y estado de campaña

- Archivos previstos: `scripts/performance/block2/campaign/policy.mjs`,
  `state.mjs`, `policy.test.mjs`, `state.test.mjs`.
- Fijar matriz exacta, condiciones, identidad y hashes. Estados y checkpoint
  atómicos; bloqueo exclusivo, validación de propietario y recuperación segura
  de un bloqueo cuyo proceso ya no existe. No borrar un bloqueo por su edad.
- Tests CA1/2/6: once tandas por tres, orden, condiciones comunes de fijas,
  cambios de identidad/política, checkpoint truncado, hashes distintos,
  crash antes/después de guardar y concurrencia. Nada de red/Docker.
- Verificar: `node --test 'scripts/performance/block2/campaign/*.test.mjs'`.
- [x] Hecho: policy/state/monitor y tests sintéticos correctos.

## 2. Adaptadores de lectura para Windows y vigilancia

- Archivos: `host.mjs`, `monitor.mjs` y respectivos tests.
- Invocar Docker/PowerShell 5.1/WSL con argumentos y timeouts; MSYS_NO_PATHCONV=1.
  Parsear estadísticas/unidades/CRLF, campos permitidos, CPU como porcentaje
  de un núcleo. Capturar eventos OOM antes de la carga y cuotas reales de k6.
- Guardas temporales aprobadas, reinicio de serie al cambiar contenedor y
  detección de huecos/fallos; sin guardas de SLO/CPU/Hikari ni reparación automática.
- Tests CA3/4/7/8: pico aislado frente a 60 s continuos; muestra ausente reinicia
  continuidad; contenedores distintos; OOM con `--rm`; timeout; PID/ID propios;
  arranque/parada de backend previsto por el runner frente a caída inesperada.
- Verificar la misma suite Node con procesos ficticios. El modo de pruebas
  no debe resolver ejecutables Docker reales ni consultar PowerShell del host.
- [x] Hecho: adaptadores Windows, eventos y timeouts; lectura real del PC pendiente del preflight.

## 3. Evidencias, privacidad, reposo y archivo

- Archivos: `evidence.mjs`, `archive.mjs` y respectivos tests.
- Consumir los helpers congelados de reference, idle, privacy, count-created y
  resultados; no copiar su lógica ni editar el kit. Importación/ejecución desde
  ruta absoluta del worktree congelado, entradas y originales inmutables.
- Identificar solo los nuevos runId de la tanda actual. Exportar rangos
  Prometheus desde antes de la carga y después de reposo; comprobar frescura,
  cobertura y series obligatorias, conservando las opcionales ausentes como tales.
- SQL final y candidatos solo de r3; contrastar las altas 201 de todas las fases.
  Las peticiones sin respuestas con descartes se conservan, no se inventa latencia.
- Copia E: por tanda en directorio nuevo, allowlist de archivos, hashes
  relativos y comprobación después de copiar; checkpoint completo al final.
  Escanear logs/exportaciones aparte de summary/samples. Sin originales borrados.
- Tests CA4/5/6/7: Prometheus error/serie vacía/hueco; GC opcional; gzip roto;
  SQL discrepante; condición compartida con runs de otra tasa; token en log;
  falta de disco; fallo a mitad de copia; corrupción; rutas Windows con espacios.
- Verificar: suite Node. No ejecutar SQL contra el PC ni cargar servicios en CI.
- [x] Hecho: originales gzip sintéticos con helpers reales, cobertura, SQL y archivo verificados.

## 4. Orquestación del runner congelado y reanudación

- Archivos: `cli.mjs`, `orchestrate.mjs`, `orchestrate.test.mjs`.
- Modos preflight/run/resume; aceptación explícita del protocolo censurado.
  Preparar los exports de la guía en el entorno del proceso, recuperar el
  secreto solo en memoria y escribir únicamente las entradas ignoradas previstas.
- Un `run.sh exp2-capacity 3 ...` por tanda, sin modificarlo ni ejecutarlo por
  fragmentos. Respetar build/restauración/reposo/meta originales. El wrapper
  recibe el exit del runner; no confundirlo con el exit 99 ya tratado internamente.
- Ante alarma detener solo k6 propio y el árbol del runner, guardar el motivo y
  salir con estado distinto de cero. No hay reintento automático de cargas.
- Resume salta las tandas completas cuyo archivo verifica. Recuperar solo
  validación/archivo cuando existan las tres repeticiones y toda la evidencia;
  una tanda a medias requiere revisión, sin renumerar ni generar resultados nuevos.
- Tests CA1–8 de extremo a extremo con runner/Docker/Prometheus/host ficticios:
  campaña completa de once invocaciones; SLO rojo/censura válidos; aborto antes de
  la siguiente tanda; reanudación sin carga duplicada; bloqueo de intento parcial.
- Verificar: suite Node y `--help`; no mediciones, humo real ni nuevos pilotos.
- [x] Hecho: once invocaciones/33 runId simulados, archivo reanudable y bloqueo de cargas parciales.

## 5. Guía exacta, revisión e integración

- Archivos: `scripts/performance/block2/campaign/README.md` y
  `changelog.d/238-unattended-capacity-campaign.md`. Enlace desde la descripción
  de #370, conservando su guía en revisión sin producir otro conflicto documental.
- Instrucciones Git Bash desde worktrees existentes: worktree de herramientas
  con commit revisado, rutas `pwd -W`/`cygpath`, preflight, run y resume; archivo
  en E:, manejo de suspensión/apagado y lectura del motivo de parada. No cambiar
  automáticamente planes de energía, Docker/WSL ni cuotas.
- Fijar versión/commit de la herramienta en el manifiesto, separada de
  KIT_VERSION=1.1.0. No volver a etiquetar v0.2.1.
- Verificar las suites block2, kit y volume-data, sintaxis de todos los bloques
  Bash y simulación completa. Maven/OpenAPI no se regeneran por cambiar solo
  herramientas/docs; la CI general aporta las regresiones habituales de la PR.
- Commit/push y PR de implementación contra develop, Refs #238, revisión de
  Nacho. No hacer merge ni lanzar la campaña del usuario desde este entorno.
- [x] Código, guía y fragmento preparados; revisión de Nacho y CI se registran en la PR.

## Verificación final

| Criterio | Pruebas previstas |
|---|---|
| CA1 matriz/runner intactos | policy.test, orchestrate.test |
| CA2 identidad antes de cargar | policy.test, orchestrate.test y helpers reference existentes |
| CA3 memoria/OOM frente a SLO/censura | monitor.test, orchestrate.test |
| CA4 cobertura y evidencia completa | monitor.test, evidence.test |
| CA5 reposo/recuentos de altas | evidence.test, orchestrate.test y count-created existente |
| CA6 archivo/checkpoint/resume | archive.test, state.test, orchestrate.test |
| CA7 Windows/privacidad | host.test, evidence.test, archive.test |
| CA8 cancelación propia | monitor.test, orchestrate.test |

- [x] `node --test 'scripts/performance/block2/**/*.test.mjs'`: 152 correctos, incluidos 33 propios.
- [x] `node --test 'scripts/performance/kit/**/*.test.mjs'`: 85 correctos.
- [x] `node --test 'scripts/volume-data/**/*.test.mjs'`: 130 correctos.
- [x] Simulación sin procesos reales de infraestructura y sin cargas HTTP.
- [x] Sintaxis Bash de la guía, enlaces locales y git diff --check.
- [x] Diff solo de archivos declarados; v0.2.0/v0.2.1 y sus worktrees intactos.
- [ ] Revisión de Nacho y CI antes de presentar la herramienta como lista.
- [x] Comprobación preflight en el Windows real de Juanjo (código7ff6590e,
  Compose5.1.1): seis servicios existentes arrancados, espera60s y resultado
  «Preflight correcto. No se han ejecutado cargas». No es otro piloto ni
  acredita las33mediciones. El fallo previo COMMAND_FAILED correspondía a
  contenedores detenidos. Revisión de Nacho pendiente.

## Riesgos y límites

Regresión Windows real de Juanjo (Compose5.1.1): `config` con solo loadtest y
observability omite backend. Reproducida en rojo (`COMPOSE_QUOTAS`), corregida
añadiendo `app` a esa consulta y verificada en verde con cuotas CPU numéricas y
memoria como cadena numérica; los valores incorrectos siguen rechazados. Una
consulta Compose real sobre fixture temporal confirma la omisión y la corrección,
sin arrancar servicios. El comparador congelado ya incluye los tres perfiles;
las consultas SQL no dependen de activar app. Guía de actualización/preflight
sin `set -euo pipefail`, con bloqueo si existe una campaña iniciada. No modifica
el runner ni los archivos de v0.2.1. El preflight real posterior queda acreditado
en el apartado de verificación, sin extender esa evidencia a la campaña completa.

- El runner no ofrece hooks entre repeticiones: la vigilancia debe estar activa
  antes de arrancarlo y reconocer sus recreaciones previstas. No sustituirlo.
- Interrupción en r2/r3: no existe reanudación segura de ese fragmento sin cambiar
  el runner. Pausar y conservar, nunca fabricar una r3 ni elegir mejores repeticiones.
- Latencias malas y VUs agotados son resultados válidos bajo el protocolo
  acordado; CPU elevada del backend o Hikari pendiente no son fallos del wrapper.
- CI Linux con dobles no certifica el funcionamiento de PowerShell/Docker Desktop
  en Windows. El preflight real debe comprobar todas sus lecturas antes de medir.
- La monitorización añade trabajo al host: intervalos fijos y comandos acotados,
  sin exportaciones pesadas durante la carga. No afirmar sobrecarga nula.
- Las guardas de memoria/huecos propuestas se aprueban antes de build; después
  quedan registradas y no se cambian a mitad de campaña para salvar un resultado.
