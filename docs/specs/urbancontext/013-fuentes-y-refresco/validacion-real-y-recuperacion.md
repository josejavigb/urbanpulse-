# 013 · Validación real y recuperación del despliegue

Refs #243/#402. Ejecutar en un worktree de etapa4, **nunca** en el entorno
Exp2 congelado, ni durante sus mediciones. Este protocolo no contiene resultados.
No acredita por sí solo014: la recepción remota, la foto y la recuperación de
entregas requieren su [validación integrada](../014-entrega-contexto/validacion-despliegue.md).

## Puertas de entrada

- Pruebas sin proveedores: spec/plan013 aprobados, SHA identificado, Docker y
  Compose disponibles; son verificaciones de implementación, no activación real.
- Descargas reales: aceptación formal de ADR-0017 y autorización de activación;
  clave propia AEMET, cuota disponible y estación6175X verificada. No activar
  otra estación ni subir presupuesto para superar un fallo.
- No ejecutar aquí fallos de red contra servicios compartidos o de compañeros.
  Solo se detienen los dos contenedores del proyecto aislado de esta guía.
- No usar `down -v`, `prune`, generación/restauración de dataset ni volúmenes
  de fotografías. Las credenciales y evidencias quedan privadas, fuera de Git.

## 1. Preparar Git Bash / Docker Desktop

Desde la raíz del worktree de desarrollo con013. Revisar cambios locales;
no hacer checkout sobre trabajo pendiente. Mantener el proyecto/nombres
que siguen: el overlay está probado para ese proyecto y aísla el volumen.

```bash
set -euo pipefail
set +x
export MSYS_NO_PATHCONV=1
git status --short
mkdir -p data/p5-validation
git check-ignore data/p5-validation/.env
if test ! -f data/p5-validation/.env; then
  cp .env.example data/p5-validation/.env
fi
notepad.exe "$(cygpath -w data/p5-validation/.env)"
```

Dejar ambos interruptores `EXTERNAL_DATA_URBAN_ENABLED` y
`EXTERNAL_DATA_AEMET_ENABLED` en `false`, y AEMET_API_KEY vacía inicialmente.
No imprimir `.env`, `docker inspect` completo ni `docker compose config`
sin `--quiet`. Si ya hay contenedores con los nombres de validación, inspeccionar
su pertenencia antes de continuar; no renombrarlos ni eliminarlos automáticamente.

```bash
dc() {
  docker compose --env-file data/p5-validation/.env -p urbanpulse-p5-validation \
    --profile app -f docker-compose.yml \
    -f services/external-data/compose.validation.yml "$@"
}
dc config --quiet
dc up --build -d --wait external-data-db external-data-service
dc ps external-data-db external-data-service
```

Solo se construyen/arrancan esos dos servicios. Sus nombres son
urbanpulse-p5-validation-db/service; el volumen es
urbanpulse-p5-validation_urbanpulse_external_data_pgdata. No se publican puertos.

## 2. Capturar evidencia mínima sin secretos

```bash
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT="data/p5-validation/$STAMP"
mkdir -p "$OUT"
git rev-parse HEAD > "$OUT/sha.txt"
docker version --format '{{.Server.Version}}' > "$OUT/docker-version.txt"
dc exec -T external-data-service curl -fsS http://localhost:8081/actuator/health/liveness > "$OUT/liveness.json"
dc exec -T external-data-service curl -fsS http://localhost:8081/actuator/health/readiness > "$OUT/readiness.json"
dc exec -T external-data-service curl -fsS http://localhost:8081/actuator/prometheus \
  | sed -n '/^external_data_/p' > "$OUT/metrics.txt"
dc exec -T external-data-db sh -c 'exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > "$OUT/copy.txt" <<'SQL'
select source,verified_at,active_version_id from catalog_sources order by source;
select source,count(*) as versions from catalog_versions group by source order by source;
select s.source,v.content_hash,count(e.external_id) as entries from catalog_sources s join catalog_versions v on v.id=s.active_version_id left join catalog_entries e on e.version_id=v.id group by s.source,v.content_hash order by s.source;
select count(*) as observations,min(observed_at),max(observed_at),max(ingested_at) from weather_observations;
select count(*) filter(where temperature_celsius is null) as no_temperature,count(*) filter(where precipitation_mm=0) as zero_rain,count(*) filter(where precipitation_mm is null) as no_rain,count(distinct metadata_hash) as metadata_versions from weather_observations;
select source,next_allowed_at,lease_until,(lease_owner is not null) as reserved from refresh_states order by source;
select source,count(*) as calls_in_last_hour from provider_call_reservations where reserved_at>now()-interval '1 hour' group by source;
SQL
```

Con proveedores apagados se espera salud de proceso/BD correcta y tablas vacías
en una base nueva. Esto **no** prueba disponibilidad de datos ni HTTP municipal.
Los timestamps de métricas del scheduler son por proceso: NaN hasta un intento
no omitido y se reinician al arrancar. El intento puede fallar antes de HTTP;
no prueba contacto con el proveedor. SKIPPED no es una comprobación/éxito nuevo.
La frescura tras reinicio se calcula con las fechas persistidas, no esas métricas.

## 3. Recuperación sin proveedores, ejecutable antes de activarlos

1. Capturar el bloque anterior. Conservar código de salida y hora UTC.
2. `dc restart external-data-service`; después `dc up -d --wait external-data-service`.
   Repetir capturas en **otro** OUT. Salud vuelve a200 sin modificar tablas.
3. `dc stop external-data-db`. La readiness debe responder503 y la liveness200.
   Recoger el código sin usar `curl -f` en la prueba negativa:

```bash
dc exec -T external-data-service curl -sS -o /dev/null -w '%{http_code}\n' http://localhost:8081/actuator/health/readiness
dc exec -T external-data-service curl -sS -o /dev/null -w '%{http_code}\n' http://localhost:8081/actuator/health/liveness
dc up -d --wait external-data-db
dc up -d --wait external-data-service
```

```bash
DEADLINE=$((SECONDS + 120))
until test "$(dc exec -T external-data-service curl -sS -o /dev/null -w '%{http_code}' http://localhost:8081/actuator/health/readiness || true)" = 200; do
  if test "$SECONDS" -ge "$DEADLINE"; then
    echo 'La readiness no recuperó dentro del plazo; conservar evidencias.' >&2
    exit 1
  fi
  sleep 2
done
```

Esperar a la siguiente validación de la conexión; repetir solo la consulta de
salud hasta200, con un plazo registrado de120s, sin generar carga. No reiniciar
la aplicación para ocultar que no recuperó sola. Capturar resultado y duración.
Si no recupera, conservar evidencia y parar; no borrar el volumen.

## 4. Fuentes reales, solo tras las aprobaciones

Editar el fichero privado con Notepad. Activar primero municipio; AEMET aún
false. `dc up -d --wait external-data-service` recrea por cambio de entorno.
Esperar el tick y capturar logs/métricas/SQL privados con fechas UTC.

- Las tres fuentes deben actualizar de forma independiente, con versiones
  activas no vacías, campos ID_BARRIO/NOMBARRIO, ID_DISMUNI/NOMBRE y EMT por
  codParada deduplicado. Los419barrios/11distritos verificados en2026 son una
  referencia histórica, no una aserción inmutable sobre el proveedor actual.
- Registrar huellas/versiones, recuentos, última verificación y geometrías
  aceptadas. No corregir datos reales a mano ni sustituirlos por fixtures.
- Un403 de un proxy/entorno, TLS fallido y respuesta del proveedor son causas
  distintas. Conservar diagnóstico saneado, sin desactivar TLS/hostname.

Después, con aprobación AEMET, introducir la clave **solo en el fichero privado**
y activar AEMET. Mantener6175X,6llamadas/h,PT1H y un retry; una descarga normal
gasta3llamadas. Respetar429/Retry-After y pausa persistida. No repetir arranques
para forzar descargas ni borrar reservas. No conservar URLs temporales ni el
sobre autenticado. No se espera que la muestra real nueva repita las10filas de
la fixture del26/12. Verificar opcionales/cero/unidades/UTC/huellas/procedencia;
una observación vieja no se presenta como actual.

## 5. Recuperación con copias reales ya disponibles

- Reiniciar solo el servicio y comparar versiones/observaciones/reservas antes
  y después: no nuevas llamadas dentro de la cadencia, sin duplicados. Las
  métricas por proceso pueden reiniciarse; las fechas/pausas de BD no.
- Reiniciar solo la BD como en3: readiness503, liveness200, recuperación sin
  perder copia. No confundir recuperación de BD con recuperación de014.
- Caída de proveedor,429, lote inválido, pérdida de reserva y fallo a mitad de
  publicación se verifican primero con los tests PostgreSQL/HTTP simulados ya
  existentes; no provocar errores deliberados contra AEMET ni cambiar sus URLs.
- En una caída real, conservar copia anterior, edad y FAILED; no acreditar
  frescura por un tick SKIPPED. Esperar cadencia/pausa antes de comprobar otra vez.
- No simular eventos de negocio ni replay manual hasta aprobar e integrar014.

Registrar caso, SHA, configuración saneada, inicio/fin UTC, observado frente a
esperado, resultado y evidencia. Una prueba no ejecutada queda «pendiente».
Al terminar: `dc stop external-data-service external-data-db`; conservar volumen
y evidencias. No hay limpieza destructiva automática. Solo compartir extractos
saneados, nunca el fichero de entorno, volcados completos ni claves.

## Contribución P5 a arquitectura final (#389) y AWS

Conservar SHA de cada proceso, imagen/JVM/PG y configuración saneada de modos,
intervalos/cuota/radio/edad. Registrar explícitamente qué proveedores y entregas
estaban activos: no acreditar la arquitectura final con todos apagados. Correlacionar
HTTP/outbox del monolito con CPU/RAM/JDBC/HTTP/recibos/refresco/frescura del
servicio externo; separar esperas del proveedor de resolución local y recoger
caída/recuperación con tiempos reales. No copiar los resultados Exp2 a esta medición.

Para el despliegue acordado por el equipo: servicio y PostgreSQL propios, puertos
de negocio/gestión solo en la red autorizada, clave de servicio/AEMET mediante
el mecanismo de secretos existente, egress HTTPS oficial con FNMT municipal y
TLS intacto. Readiness de proceso/BD separada de disponibilidad de proveedores;
backup/restauración de recibos/fotos independiente de la retención meteorológica.
P5 entrega OpenAPI externo y actualización de sus nodos C4 cuando la función
exista; la infraestructura AWS y los permisos comunes se coordinan con su dueño.
No se introducen nuevos recursos, librerías ni cuotas de rendimiento sin el plan
aprobado y evidencia. 014 sigue pendiente de aprobación/implementación, no se
presenta como servicio de contexto integrado por existir únicamente013.
