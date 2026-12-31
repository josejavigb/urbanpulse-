# Validar entrega remota y recuperación

Solo en el worktree de etapa4 y un proyecto de desarrollo dedicado, nunca en
el worktree/tag/Compose de Exp2 ni durante las mediciones del mismo ordenador.
No usar `down -v`, `prune` ni tocar las referencias/pool/volúmenes congelados.
Los siguientes pasos son un protocolo, no resultados ya obtenidos.

Para preparar el stack completo sin colisiones con los contenedores conservados
de Exp2, usar los [comandos Windows integrados](comandos-validacion-integrada-windows.md).
El overlay de esa guía aísla todos los servicios; el overlay013 de abajo solo dos.

Reparto, pendientes y contribución a la medición final:
[cierre de P5](cierre-entrega.md). Las pruebas de resiliencia son una sesión
separada de #389; no se inyectan fallos durante una repetición de rendimiento.

1. Identificar SHA de la PR014 y pasar tests; guardar el par RS256 de desarrollo
   y una clave interna propia en `.env` ignorado. No copiar `.env` a evidencias.
2. Comprobar `docker compose --profile app config --quiet`. Levantar el perfil
   app/observability con el procedimiento de desarrollo habitual. Confirmar
   `URBANPULSE_CONTEXT_MODE=remote` y clave interna coincidente sin imprimirlas.
   Antes del corte, con el consumidor local todavía activo, comprobar que no
   quedan publicaciones de `IncidentUrbanContextListener` pendientes. Si las hay,
   detener el corte y resolverlas con el equipo: no borrarlas ni darlas por
   completadas al cambiar de modo. Las nuevas altas remotas usarán el evento
   durable `ContextResolutionRequested`; las fotos existentes se conservan.
3. Seguir la validación real de fuentes de [013](../013-fuentes-y-refresco/validacion-real-y-recuperacion.md).
   No repetir la comprobación de charset AEMET: ya está acreditada. Activar
   proveedores conscientemente, conservar cuota y no publicar cuerpos/URLs firmadas.
4. Crear una incidencia de prueba por la UI como ciudadano. Con operador, abrir
   su contexto: sin primera copia puede verse ausencia404; después debe persistir
   foto con barrio/distrito/candidatos y observación AEMET elegible o ausencia explícita.
   Ver estación, fecha, unidades y atribución; no comparar con el tiempo actual.
5. Detener **solo** `external-data-service` del proyecto dedicado. El contexto
   anterior sigue200 y una nueva alta sigue201; su contexto queda ausente/pending.
   Guardar cantidad/edad de publicaciones pendientes antes de recuperar.
6. Volver a arrancar ese servicio; esperar el reenvío del registro. La foto nueva
   aparece una vez, las publicaciones drenan y la selección anterior se conserva.
   No borrar publicaciones ni cambiar cuotas/circuitos para lograrlo.
7. Interrumpir/reanudar la BD externa con los pasos de013: readiness falla y
   liveness vive. Después, una reentrega conserva recibo/foto sin recalcularla.
8. Unir dos incidencias con fotos distintas y separar un reporte. La superviviente
   mantiene su foto; la nueva operativa usa el origen del reporte separado, con
   UUID operativo para auditoría y candidatos/selección históricos conservados.
9. Guardar capturas saneadas de salud, métricas/colas y UI, SHA y horas UTC.
   Comprobar consumo de `IncidentDistrictsChanged` con Javier cuando su listener
   esté integrado. No certificar el panel de otro bloque por publicar el evento.

Métricas propias: `urbancontext.delivery` (stored/rejected/invalid),
`urbancontext.district_sync` (updated/failed), `external_data.*`, HTTP/Hikari y
publicaciones JDBC comunes. Sin etiquetas de UUID/coordenadas/datos personales.
El servicio externo solo expone API interna por clave; no se añade JWT público.
El microservicio no tiene acceso a PostgreSQL del monolito ni a sus fotografías adjuntas.

## Evidencia para el cierre de F4 y la entrega final

La implementación y sus tests no sustituyen estas comprobaciones sobre el
despliegue integrado, con SHA/configuración identificados y sin secretos:

| Requisito | Evidencia que debe conservarse |
|---|---|
| Proceso y PostgreSQL independientes | Servicios/red y bases distintas; salud, migraciones y persistencia después de reiniciar solo el servicio |
| Open Data y AEMET reales | Fechas de importación/observación, fuente, unidades y atribución; no guardar clave, sobre ni URLs temporales |
| Extracción y refresco periódico | Estado persistido de intentos/éxitos, siguiente intervalo y copia utilizable tras fallo del proveedor; no reducir intervalos para acelerar la demo |
| Contexto y degradación (RF21–RF24/RF26) | Alta201 con servicio caído, entrega pendiente y recuperación única; distrito/activos y weather elegible o ausencia explícita visibles en detalle |
| Historia y distritos | Fotos/selecciones originales tras unión y split; copia completa del catálogo y prueba conjunta del consumidor del panel con Javier |
| Observabilidad y medición final (#389) | Salud, métricas por proceso/BD, antigüedad y drenaje de publicaciones, CPU/pool y errores, con fuentes realmente activas |
| Despliegue AWS | Variables privadas y destino interno correctos, sin puertos de BD/API interna públicos; recorrido externo y recuperación sobre la configuración desplegada, coordinados con el responsable de infraestructura |

C4, los contratos OpenAPI y las variables de despliegue están versionados con
014. Las evidencias de esta tabla siguen pendientes hasta ejecutarlas; no se
cierran con un healthUP obtenido dejando apagados los proveedores. El protocolo
de Exp2 es independiente y no se modifica para estas verificaciones.

## Comandos de lectura para el proyecto aislado de 013

Después de levantar ese proyecto desde su worktree de etapa4, abrir Git Bash.
No ejecutarlos durante Exp2 en el mismo ordenador. Las claves ya deben estar en
el fichero privado indicado por013; no se imprimen ni se incluyen en el archivo.

```bash
export MSYS_NO_PATHCONV=1
P5_ENV=data/p5-validation/.env
test -f "$P5_ENV"
p5_compose() {
  docker compose -p urbanpulse-p5-validation --env-file "$P5_ENV" --profile app \
    -f docker-compose.yml -f services/external-data/compose.validation.yml "$@"
}
OUT="data/p5-validation/014-$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$OUT"
git rev-parse HEAD > "$OUT/sha.txt"
p5_compose config --quiet
p5_compose exec -T external-data-service curl -fsS http://localhost:8081/actuator/health/readiness > "$OUT/readiness.json"
p5_compose exec -T external-data-service curl -fsS http://localhost:8081/actuator/prometheus \
  | sed -n '/^external_data_/p' > "$OUT/metrics.txt"
p5_compose exec -T external-data-db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "select source,verified_at from catalog_sources; select station_id,count(*),max(observed_at) from weather_observations group by station_id; select count(*) as receipts from resolution_receipts;"' > "$OUT/database.txt"
```

Conservar esos ficheros sin claves. Para verificar el catálogo por la API interna,
la clave se expande **dentro del contenedor** y curl no usa salida verbose:

```bash
p5_compose exec -T external-data-service sh -c 'curl -fsS -H "X-Service-Key: $EXTERNAL_DATA_SERVICE_KEY" "http://localhost:8080/internal/v1/districts?pageSize=2"' > "$OUT/district-page.json"
```

Sin importación inicial se espera503, no se toma como resultado válido un catálogo
inventado. La prueba de caída de servicio/BD del proyecto aislado solo acredita
resiliencia del propio servicio; el recorrido del monolito/fotos se valida por
los pasos4–8 en un despliegue integrado, con su configuración y cuentas reales.

## Registro de casos reales

Ejecutar después de integrar el incremento o identificar el head autorizado en
un entorno de desarrollo dedicado. El overlay013 solo aísla los dos contenedores
externos: **no aísla los nombres/puertos del monolito, frontend o auditoría**.
No levantar todo el Compose con ese overlay suponiendo que es otro stack completo.
El despliegue integrado debe estar preparado por su responsable y separado de
Exp2; no se detienen ni se renombran contenedores de mediciones para hacerle sitio.

| Caso | Acción y observación esperada | Evidencia y condición de cierre |
|---|---|---|
| V1 fuentes municipales | Activar013 conscientemente; cada catálogo publica una versión completa, con sus campos y CRS reales | Huellas, fechas y recuentos SQL. Sin fixtures como sustituto;419/11 son referencias históricas, no umbrales fijos |
| V2 AEMET | Activar6175X con clave privada; mantenerPT1H/6llamadas por hora/P7D y6h/25km | Recuentos/fechas y campos opcionales, unidades y atribución. No repetir la comprobación de charset del30/12; no subir sobres/URLs temporales |
| V3 alta y foto | Crear por la UI una incidencia propia después de la primera copia municipal válida | Alta201 sin esperar HTTP; una foto local y un recibo externo para su entrega. Weather elegible o ausencia explícita, nunca cero inventado |
| V4 servicio caído | Detener solo el servicio externo; leer una foto anterior y crear otra incidencia de prueba | Foto anterior200, alta201 y publicación incompleta. Recuperar servicio: una sola foto nueva y drenaje; selección anterior intacta |
| V5 base externa caída | Detener solo su PostgreSQL | Readiness503/liveness200; tras arrancar la BD, readiness200 sin reiniciar el proceso para ocultar el fallo. Volver a consultar foto/recibo ya existentes |
| V6 reinicio del monolito | Con una entrega pendiente real y el servicio externo recuperado, reiniciar solo el monolito del entorno dedicado | Se conserva la publicación/eventId y se obtiene una foto. No borrar publicaciones ni cambiar reintentos, Hikari o circuitos |
| V7 unión y separación | Con dos reportes de prueba y fotos/selecciones distintas, usar las acciones autorizadas de unión/split | Superviviente conserva su foto; separada usa el origen del reporte. Ausencia no hereda la otra foto. Comparar hashes privados antes/después, UUID operativo correcto en auditoría |
| V8 distritos | Consultar la página interna y esperar la copia completa, sin acelerar el intervalo | Catálogo/versiones coherentes; validar con Javier el conjunto0/1/N en el panel. Publicar el evento no acredita por sí solo su consumidor |
| V9 proveedor indisponible | En una caída real, conservar copia anterior y estados de refresco; para fallos deliberados usar las pruebas HTTP simuladas existentes | Edad/calidad y pausa/último éxito persistidos. No provocar429 ni editar URLs contra AEMET; no confundir SKIPPED con éxito |

Guardar por caso: SHA/imagen, horasUTC, observado frente a esperado, resultado y
rutas privadas de evidencia. Marcar «pendiente» lo no ejecutado y «fallido» lo
contrario al contrato. Los UUID/ids de las incidencias de prueba, tokens, fotos y
snapshots completos quedan fuera de Git. Solo compartir extractos saneados.

Para verificar la cola del **monolito dedicado**, estas consultas son solo lectura;
no se ejecutan contra la referencia de Exp2 ni se exporta serialized_event:

```sql
select event_type,listener_id,count(*) as pending,
       min(publication_date) as oldest_publication
from event_publication where completion_date is null
group by event_type,listener_id order by event_type,listener_id;

select count(*) as legacy_pending
from event_publication
where completion_date is null and listener_id like '%IncidentUrbanContextListener%';
```

El conteo es evidencia de pendientes, no de recibos confirmados ni de causas de
fallo. La edad de publicación no es el tiempo de adquisición de Hikari ni la
antigüedad meteorológica. Si quedan pendientes del listener local antes del corte,
parar y coordinar su resolución; nunca borrarlos para obtener cero.

En la **BD externa dedicada**, comparar agregados antes/después de la caída:

```sql
select count(*) as receipts,count(distinct event_id) as distinct_events,
       count(*) filter(where response_json is not null) as with_response
from resolution_receipts;
select source,verified_at,active_version_id from catalog_sources order by source;
select count(*) as observations,min(observed_at),max(observed_at)
from weather_observations;
```

Con otros usuarios activos, el total puede crecer legítimamente: comprobar la
entrega de la incidencia de prueba en privado, sin concluir duplicación por un
cambio del total global. Para comparar la foto, usar una huella de su contenido
y de la selección antes/después; no copiar snapshots con coordenadas al informe.
La foto histórica no se actualiza al refrescar fuentes (D-UC6). El replay genérico
no recupera la foto local (D-UC7), y no se usa como prueba positiva de V4/V6.
