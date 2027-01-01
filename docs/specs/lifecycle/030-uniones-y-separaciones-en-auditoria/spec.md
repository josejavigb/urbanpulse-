---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF12, RF16, RF18]
autor: Jose Javier
fecha: 2027-01-01
---

# 030 · Uniones y separaciones en la auditoría

## Objetivo

Que el auditor entienda qué pasó con una incidencia que se unió a otra o que salió de una separación, y que esas dos acciones no falseen los tiempos por estado.

Hoy el UUID de la otra incidencia va dentro de un texto. Por eso su historia no enseña la unión, y los periodos no la tienen en cuenta.

Issue: [#442](https://github.com/josejavigb/urbanpulse-/issues/442)

## Alcance

- Incluye:
  - El UUID de la otra incidencia como dato propio, desde `incidents` hasta el panel.
  - La historia por cualquiera de los dos UUID.
  - El periodo que corta una unión y el que abre una separación.
- Fuera de alcance:
  - Guardar el motivo de unir o separar. Hoy no se guarda en ningún sitio (D-38 de `incidents`).
  - Completar los eventos anteriores a este cambio (decisión 2).
  - Seguir varias uniones seguidas. Si D se une a C y C a A, la historia de D enseña la primera, y desde ahí se abre la de C.

## Decisiones de diseño

1. **Un solo campo, `relatedIncidentUuid`, para las dos acciones.** El tipo del evento ya dice qué es la otra incidencia:

   | Evento | `incidentUuid` | `relatedIncidentUuid` |
   |---|---|---|
   | `INCIDENT_MERGED` | La que sigue | La absorbida |
   | `INCIDENT_SPLIT` | La de origen | La nueva |

   - **Se descartan** `absorbedUuid` y `newUuid`, los nombres del [DD-003](../../../design-docs/DD-003-servicio-auditoria.md): serían dos campos, dos validaciones y dos condiciones para el mismo dato (**mantenibilidad**).
2. **Los eventos anteriores se aceptan y se leen como hasta ahora.** No se extrae el UUID de su texto.
   - El registro es de solo añadir, así que los guardados no se pueden completar. Además, su texto se puede borrar.
   - No falsean ninguna cifra: solo les falta el vínculo.
   - **Se descarta** leer el texto al recibirlos: sería código permanente para unos pocos eventos (**mantenibilidad**).
3. **En el servicio, el dato es una columna calculada a partir de `payload`**, donde ya se guarda todo lo que no tiene columna.
   - Se rellena sola, también en un evento que llegó con el dato antes de actualizar el servicio. No hay que modificar ninguna fila del registro (**fiabilidad**).
   - Coste: PostgreSQL reescribe la tabla una vez, al migrar. En una prueba con 606.000 eventos tardó 7 s.
4. **El periodo cortado por una unión se guarda con una marca, y los indicadores no lo cuentan.** No es un tiempo real de trámite, y acortaría la mediana.
   - **Se descarta** no guardarlo: no se distinguiría de una incidencia que sigue abierta.
5. **Cada evento recalcula los periodos de una sola incidencia**, como en la [spec 024](../024-consultas-de-auditoria/spec.md): en una unión, la absorbida, y en una separación, la nueva. Los de la otra no cambian. Como siempre se calcula desde el registro, el orden de llegada da igual (**fiabilidad**).
6. **`audit_logs` también guarda el dato.** Con el envío apagado es el único registro: si el detalle queda vacío y no hay columna, se perdería con qué incidencia se unió (**fiabilidad**).

## Criterios de aceptación

**El dato**

1. Dada una unión, cuando se audita, entonces `relatedIncidentUuid` es el UUID de la absorbida y no hay detalle. En una separación, es el de la nueva.
2. Dado ese evento, entonces el dato llega al servicio en `data.relatedIncidentUuid`, y lo devuelven `GET /api/v1/audit-events` y `GET /api/v1/audit-logs`. En las demás acciones es nulo.
3. Dada una publicación pendiente con el formato anterior, cuando se reenvía, entonces se guarda en los dos registros con su detalle y sin el dato nuevo.
4. Dada una unión o una separación ya guardada con el formato anterior, entonces sale en la historia de su `incidentUuid`, con su detalle, y no crea ni corta periodos.
5. Dado un evento con el dato que llegó antes de actualizar el servicio, cuando se migra, entonces se encuentra por los dos UUID.
6. Dado un `relatedIncidentUuid` que no es un UUID completo, entonces el servicio responde 422 `VALIDATION_ERROR` y no guarda nada.

**La historia**

7. Dada una unión, cuando se filtra por el UUID de cualquiera de las dos, entonces sale el evento, una sola vez. Igual con una separación.
8. Dados otros filtros o varias páginas, entonces se aplican igual a los eventos encontrados por el segundo UUID.
9. Dado el panel, entonces cada evento dice cuál es la otra incidencia y enlaza a su historia:

   | Qué se mira | Unión | Separación |
   |---|---|---|
   | La lista, o la historia de la que sigue o la de origen | "Incidencia absorbida: …" | "Incidencia nueva: …" |
   | La historia de la absorbida o la nueva | "Unida a: …" | "Separada de: …" |

10. Dada la pantalla `/audit-logs`, entonces una unión o una separación dice cuál es la otra incidencia y enlaza a su historia en el panel. Una entrada anterior sigue enseñando su detalle.

**Los periodos**

11. Dada una incidencia en `REPORTED` o `VALIDATED`, cuando se une a otra, entonces su periodo termina en ese momento, marcado. `state-durations` no lo cuenta, ni en la mediana, ni en el p90, ni en el número de periodos.
12. Dada esa misma incidencia, entonces sus periodos anteriores a la unión sí cuentan.
13. Dada la incidencia que sigue o la de origen, entonces sus periodos no cambian al unir ni al separar.
14. Dada una separación, cuando se valida la incidencia nueva, entonces tiene un periodo en `REPORTED` desde la separación hasta la validación, y cuenta.
15. Dadas una unión y una separación, entonces cuentan como una acción cada una en `activity` y en `staff-activity`, igual que hoy.

**Repetidos y desordenados**

16. Dados los eventos de una unión y de una separación, cuando llegan en cualquier orden, repetidos o dos a la vez, entonces los periodos son los mismos.
17. Dados esos eventos, cuando se reconstruyen las tablas resumen, entonces quedan igual que al recibirlos uno a uno.

**Comparación de los dos registros**

18. Dado un `relatedIncidentUuid` distinto en `audit_logs` y en el servicio, entonces `audit-compare` lo da como diferencia.

## Ejemplo de punta a punta

Ana y Luis avisan de la misma farola. La incidencia de Ana es la 41 (UUID `aaaa…`) y la de Luis, la 42 (`bbbb…`). `search` las propone como duplicadas.

| Hora | Qué pasa |
|---|---|
| 10:00 | Ana da de alta la 41 |
| 11:00 | Luis da de alta la 42 |
| 12:00 | El operador valida la 42 |
| 15:00 | El operador une la 42 a la 41 |
| 16:00 | El operador separa el reporte de Luis: nace la 43 (`cccc…`) |
| 19:00 | El operador valida la 43 |

La unión se pide desde el candidato (spec [`search/016`](../../search/016-unir-desde-el-candidato/spec.md)):

```http
POST /api/v1/search/duplicates/{candidateId}:merge
Idempotency-Key: 5f0c…

{ "survivorIncidentId": 41, "reason": "Mismo aviso" }
```

Al servicio llega:

```json
{ "eventId": "9d2e…", "type": "INCIDENT_MERGED", "version": 1, "occurredAt": "2027-01-04T15:00:00Z",
  "incidentUuid": "aaaa…", "actor": { "id": 8, "role": "OPERATOR", "name": "Olga" },
  "data": { "relatedIncidentUuid": "bbbb…" } }
```

- **Historia de `bbbb…`:** alta, validación y "Unida a: aaaa…".
- **Historia de `cccc…`:** "Separada de: aaaa…" y validación.
- **Periodos:**

  | Incidencia | Estado | Periodo | ¿Cuenta? |
  |---|---|---|---|
  | `bbbb…` | `REPORTED` | 11:00 a 12:00 | Sí |
  | `bbbb…` | `VALIDATED` | 12:00 a 15:00 | No: lo corta la unión |
  | `cccc…` | `REPORTED` | 16:00 a 19:00 | Sí |

  La 41 sigue en `REPORTED`, así que todavía no tiene ninguno.

## Contrato (ADR-0008)

Solo se añade un campo de salida. Rutas, parámetros, permisos y errores no cambian.

| Ruta | Cambio |
|---|---|
| `GET /api/v1/audit-events` (servicio) | `relatedIncidentUuid` en cada evento, nulo si no hay. `incidentUuid` busca por los dos |
| `GET /api/v1/audit-logs` (aplicación) | `relatedIncidentUuid` en cada entrada, nulo si no hay. Sus filtros no cambian |
| `POST /internal/v1/audit-events` (servicio) | `data.relatedIncidentUuid`, opcional. Si viene, debe ser un UUID completo |

## Eventos (ADR-0004)

- `AuditableAction` gana `relatedIncidentUuid`, opcional, que se añade con `withRelatedIncident(uuid)`. Una publicación guardada sin él se lee con el dato vacío.
- El sobre sigue en `version` 1: el campo es opcional.
- `IncidentsMerged` e `IncidentReportSplit` no cambian.

## Datos (ADR-0005)

Dos migraciones nuevas, una en cada base. Las ya integradas no se tocan.

| Base | Cambio |
|---|---|
| Servicio | `audit_events.related_incident_uuid`, calculada, con un índice solo para las filas que lo tienen |
| Servicio | `incident_state_periods.ended_by_merge`, falso por defecto |
| Aplicación | `audit_logs.related_incident_uuid`, que admite nulos |

**Despliegue:** primero el servicio y después la aplicación. Si va al revés no se pierde nada, pero hay que [reconstruir las tablas resumen](../../../../services/audit/README.md#reconstruir-las-tablas-resumen) una vez.

## Impacto en otros módulos

| Módulo | Cambio mínimo |
|---|---|
| `shared` | Un campo y un método en `AuditableAction` |
| `incidents` | Las dos publicaciones de `IncidentService`: el UUID pasa del detalle a su campo |
| `identity` | El sobre, la columna de `audit_logs` y su respuesta |
| `frontend` | El panel de auditoría y `/audit-logs` |
| `scripts/audit-compare` | Compara un campo más |

- **Caché de los tiempos por estado** ([spec 025](../025-cache-de-indicadores/spec.md)): no cambia ni su clave ni su plazo. Una unión o una separación puede tardar hasta 60 s en notarse en `state-durations`, como cualquier otro evento. La historia no pasa por la caché.
- **Copia de la auditoría anterior** (spec 026, aún sin integrar): su script arma el mismo sobre, así que debe incluir el campo. Lo añade la PR que se integre después.
- **DD-003, DD-004 y specs `incidents/018`, `shared/005` y 024:** una nota con fecha donde dicen otra cosa.

## Supuestos

- `[CONFIRMADO]` Solo se absorbe una incidencia en `REPORTED` o `VALIDATED`, y después ya no cambia de estado (spec `incidents/018`).
- `[CONFIRMADO]` Una separación no publica `INCIDENT_CREATED`: el periodo solo lo puede abrir `INCIDENT_SPLIT`.
- `[CONFIRMADO]` El servicio actual acepta `data.relatedIncidentUuid` sin conocerlo, y lo guarda en `payload`.
- `[CONFIRMADO]` No hace falta completar los eventos anteriores (decisión 2).

## Preguntas abiertas

Ninguna.
