# Arquitectura de UrbanPulse

- **Qué existe y cómo se relaciona:** el modelo C4 en Structurizr DSL (`workspace.dsl`). Es la **fuente única**: los diagramas se generan a partir de él, no se dibujan a mano.
- **Por qué es así:** las decisiones de arquitectura (ADR) están en [`adrs/`](adrs/README.md). Structurizr las muestra en la pestaña **Decisions**.

## Ver los diagramas en local

Desde esta carpeta (`docs/architecture`), en segundo plano para que la consola no bloquee el servidor:

```powershell
# PowerShell
docker run -d --name structurizr -p 8090:8080 -v "${PWD}:/usr/local/structurizr" structurizr/structurizr local
```

```bat
:: CMD
docker run -d --name structurizr -p 8090:8080 -v "%cd%:/usr/local/structurizr" structurizr/structurizr local
```

Abre http://localhost:8090 (no el 8081, que es el puerto de gestión del backend). Para ver los cambios, edita `workspace.dsl`, guarda y refresca el navegador. Para pararlo: `docker rm -f structurizr`.

- Si la página no carga, el error está en `.structurizr/logs/structurizr.log`. Esa carpeta no se sube al repositorio.
- Si colocas cajas a mano, la posición se guarda en `workspace.json`, que **sí** se versiona.
- Sin Docker, puedes pegar `workspace.dsl` en https://playground.structurizr.com (los ADR no se verán allí).

## Vistas

| Clave | Qué muestra |
|---|---|
| `Contexto` | Nivel 1, visión objetivo. Lo marcado como Futuro aparece con borde discontinuo |
| `Contenedores` | Nivel 2, visión objetivo |
| `Componentes` | Nivel 3: bloques funcionales del backend (P1–P5) |
| `ContextoPreliminar` | Nivel 1, solo el alcance de la versión preliminar |
| `ContenedoresPreliminar` | Nivel 2, solo el alcance de la versión preliminar |
| `Operacion` | Nivel 2: herramientas de operación (Prometheus, Grafana, `postgres_exporter` y k6) junto al backend y su base de datos (ADR-0027) |

## Reglas

- Un elemento entra en la versión preliminar cuando se le quita el tag `"Futuro"`.
- Las herramientas de operación llevan el tag `"Operación"`: no son parte de la aplicación y solo salen en la vista `Operacion`.
- Las relaciones se declaran al nivel más bajo que conozcamos (componentes o contenedores). Las de niveles superiores se deducen.
- Todo cambio arquitectónico relevante actualiza a la vez este modelo, un ADR y las pruebas. Con IA: skill `adr` en `.agents/skills/adr/`.
- `urbanpulse-c4-inicial.drawio` es el boceto inicial, se guarda solo como histórico y no se mantiene (ADR-0002).
