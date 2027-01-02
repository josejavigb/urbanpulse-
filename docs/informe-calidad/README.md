# Informe de calidad · práctica de k6

Informe común de los cuatro experimentos de la etapa 3 (reparto, Q8; issue #240). Cada responsable escribe su experimento a partir de la [plantilla](plantilla-experimento.md); este fichero reúne el entorno común, las reglas y las conclusiones.

> **Estado:** sin resultados oficiales. La versión medida ya está congelada (`v0.2.0`, #234); cada experimento rellena lo suyo al medir.

## Experimentos

| # | Experimento | Pregunta | Responsable | Issue | Informe |
|---|---|---|---|---|---|
| 1 | Línea base | ¿Cuánto tarda cada operación sin carga y cumple su SLO? | Nacho | #237 | [exp1-linea-base.md](exp1-linea-base.md) |
| 2 | Capacidad | ¿Con cuántos usuarios o qué tasa de llegada deja el sistema de cumplir sus SLO? | Juanjo | #182, #184 | [exp2-capacidad.md](exp2-capacidad.md) |
| 3 | Pico de altas | ¿Cómo afecta un pico de altas a quien consulta el mapa, y cuánto tarda en recuperarse? | Javi | #239 | [exp3-pico.md](exp3-pico.md) |
| 4 | Volumen de datos | ¿Cómo cambian las operaciones de 1.000 a 1.000.000 de incidencias, y qué aportan los índices? | José y Fernando | #195, #229 | [exp4-volumen.md](exp4-volumen.md) |

## Entorno común

Todas las mediciones finales se hacen igual (reparto, sección 5; DD-007, RC-03 y R-1):

- **Máquina:** cada experimento se mide entero en una sola máquina, la de su responsable, con lo demás cerrado (decisión del equipo del 2026-12-18). Todas sus condiciones y repeticiones van en ella: el kit no junta repeticiones de máquinas distintas. Cada informe la describe (CPU con núcleos e hilos, RAM, disco, sistema operativo y la memoria y CPU que tiene Docker o WSL2) y da sus conclusiones para esa máquina. No se comparan valores absolutos entre experimentos: ninguno depende de los números de otro (el 3 tiene su propia fase de calentamiento como referencia).
- **Código:** la etiqueta congelada `v0.2.0` (#234), en el commit `0caed20e` de `main` (fusión de #366), con el CI en verde en ese commit (`build`, `frontend`, `performance-smoke` y `observability`). El ensayo de la versión congelada, con una repetición del experimento 1 que no vale como resultado oficial, está en [#234](https://github.com/josejavigb/urbanpulse-/issues/234#issuecomment-7843235688). Los experimentos 3 y 4 se miden sobre `v0.2.1`, que solo añade sus scripts: `git diff v0.2.0 v0.2.1 -- src frontend` tiene que salir vacío, y cada informe lo dice. Incluye algunas funcionalidades de la etapa 4 que entraron en `develop` antes de congelar (reparto, sección 4): equipos de técnicos (#327), confirmación de la resolución por el ciudadano (#329), asignación a un técnico o equipo (#317), plazo de cierre por categoría (#330), reasignación en curso (#331), filtro de notificaciones por fecha (#332) y auditoría y métrica del alta de incidencias (#333), además del `uuid` de la incidencia (#292, ADR-0018) y la subida de adjuntos con reserva (#313, ADR-0028). De las operaciones medidas, la que cambia es `create_incident`, que con #333 escribe también la auditoría. La firma RS256 y el canal de entrega entre servicios no están en la etiqueta.
- **Deuda abierta que afecta a lo medido:** en las versiones medidas, la bandeja por departamento carga todos los ids con `incidentIdsAssignedTo` (D-L8 de `lifecycle`). El resultado está en el [experimento 4](exp4-volumen.md#bandeja-por-departamento).
- **Datos:** la base de referencia restaurada antes de cada repetición con `scripts/volume-data` (tamaño y huella de `dataset_info`): —. La plantilla se genera con el `scripts/volume-data` de la misma etiqueta que se mide, y su `scriptVersion` queda en el `meta.json` de cada repetición. Las plantillas anteriores a la versión 2 no tienen las cuentas con contraseña que usa k6, y `setup()` falla.
- **k6:** en contenedor (perfil `loadtest`), en la misma máquina que la aplicación. Se vigila la CPU de k6, y en los experimentos de carga (2 y 3) se limita la CPU de cada contenedor o se justifica por qué no.
- **Repeticiones:** al menos tres por condición.
- **SLO:** los de la sección 7.2 del DD-007. Si la línea base obliga a corregir alguno, se corrige en el DD-007 y se dice aquí.

## Reglas comunes

- **Tablas:** salen de `node scripts/performance/kit/report.mjs <carpeta de la condición>`, no se escriben a mano. Cada tabla se guarda en [`resultados/`](resultados/) como `expN-<condición>.md`.
- **Una condición, una carpeta con los mismos datos y el mismo código.** Si cambia el tamaño de la base (por ejemplo, de 1.000 a 100.000 incidencias), es otra condición. Si se mezclan en una carpeta, `report.mjs` ve huellas de datos distintas y da la operación como "no verificable".
- **Percentiles, nunca medias.** Se dan p50, p95 y p99.
- **Variabilidad:** la mediana de las repeticiones con su mínimo y su máximo. Nunca la media de percentiles: la mediana de tres p95 describe esos tres valores, no el p95 de todas las peticiones.
- **`dropped_iterations`:** cada experimento con modelo abierto (tasa de llegada) da su valor por repetición y explica qué significa. En un modelo cerrado (usuarios fijos, como el experimento 1) siempre es 0, y se dice.
- **Errores:** se separan los errores HTTP (5xx y red, `http_req_failed`) de los fallos funcionales (*checks*), sin contar dos veces una petición.
- **Sin datos no hay conclusión.** Un valor que falta se escribe "no verificable", nunca 0.
- **Lo que no se sube:** las muestras crudas (`scripts/performance/results/`, ignorada por git), los tokens y los ids. Solo las tablas, las capturas y el `meta.json` resumido.

## Capturas de Grafana

Las gráficas son capturas de los paneles de Grafana (perfil `observability`), sin código propio:

- **Paneles:** los de los tableros *Monolito*, *Base de datos del monolito* y, con los servicios nuevos, *Resiliencia*. Cada experimento dice cuáles usa.
- **Rango:** la fase de medida de la repetición, en UTC, con el calentamiento fuera. Se anota el rango exacto debajo de la captura.
- **Qué repetición:** la que tiene el p95 mediano de la operación principal. Las demás se ven en la tabla de variabilidad.
- **Fichero:** `capturas/expN-<condición>-<panel>.png`, en esta carpeta.
- **Pie de cada captura:** el tablero, el panel, el rango UTC, la condición y la repetición.

## Conclusiones generales

Se escriben al final, con los cuatro experimentos medidos:

- qué SLO se cumplen y cuáles no, y si alguno se corrigió tras la línea base;
- el primer cuello de botella observado y la métrica que lo muestra;
- límites de validez: una máquina por experimento, k6 junto a la aplicación y sin red real (la disponibilidad y la latencia de red solo se validan en la nube).
