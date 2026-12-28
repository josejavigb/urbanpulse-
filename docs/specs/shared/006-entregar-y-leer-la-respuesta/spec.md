---
estado: implementada    # borrador | aprobada | implementada
modulo: shared
rf: [RF21, RF22, RF23, RF24, RF26]
autor: Nacho
fecha: 2026-12-28
---

# 006 · Entregar un evento y leer la respuesta del servicio

Amplía la spec [`shared/004`](../004-canal-de-entrega-entre-servicios/spec.md) (canal de entrega, ADR-0023 y ADR-0025). La necesita la entrega del contexto al servicio de datos externos (spec [`urbancontext/014`](../../urbancontext/014-entrega-contexto/spec.md), #243), que P5 propuso en #402.

## Objetivo

Hoy `ServiceDeliveryClient.deliver` dice si el servicio recibió el evento, pero tira el cuerpo de la respuesta. El monolito necesita leerlo en un caso: al pedir el contexto de una incidencia nueva, el servicio de datos externos responde con el contexto resuelto, y `urbancontext` guarda esa foto en el monolito. Esta spec añade al cliente común un método que entrega igual que `deliver` y además devuelve la respuesta ya leída, con un tipo concreto. Así nadie escribe un segundo cliente HTTP con sus propios reintentos.

## Alcance

- Incluye:
  - Un método nuevo en `ServiceDeliveryClient`, `deliverAndRead`, que devuelve la respuesta del 2xx convertida al tipo que pide quien llama.
  - Las mismas reglas que `deliver`: tiempos de espera, reintentos, circuito por destino, clave de servicio, clasificación de errores, `failed_events` y métricas.
  - Qué pasa si el 2xx trae una respuesta que no se puede leer: vacía, que no es JSON, que no encaja con el tipo o que pasa del tamaño máximo.
  - Un tamaño máximo de respuesta, configurable.
- Fuera de alcance:
  - El contrato de `/internal/v1/context-resolutions` y el tipo de la respuesta: los define P5 en `urbancontext/014`.
  - El listener de `urbancontext` que lo usa y dónde guarda la foto: también son de P5.
  - Cambiar `deliver`: su firma y su comportamiento no cambian, y la auditoría (#387) sigue igual.
  - Reintentar desde el `ADMIN` una entrega que leía la respuesta (ver "Supuestos").

## Criterios de aceptación

1. Dado un destino que responde 201 o 200 con un JSON que encaja con el tipo pedido, cuando se llama a `deliverAndRead`, entonces devuelve la respuesta entregada, con su código y el objeto ya leído.
2. Dado un JSON con campos que el tipo no tiene, cuando se lee, entonces se ignoran (lector tolerante): el servicio puede añadir campos sin romper el monolito.
3. Dado un 2xx con el cuerpo vacío, que no es JSON (por `Content-Type` o por contenido), que no encaja con el tipo o que pasa del tamaño máximo, cuando se lee, entonces el evento va a `failed_events` con el código 2xx que dio el servicio, cuenta en `sli_failed_events` y el método devuelve una entrega rechazada, sin objeto. Un 2xx en `failed_events` solo puede ser una respuesta ilegible, así que el `ADMIN` lo distingue en el listado sin columnas nuevas. No se reintenta: el servicio ya respondió y repetir no lo arregla.
4. Dado un fallo transitorio (408, 429, 5xx, error de red o tiempo agotado), cuando se llama a `deliverAndRead`, entonces se reintenta como en `deliver` y, si se agotan los intentos, lanza `DeliveryUnavailableException`. Leer el cuerpo cuenta dentro del tiempo de cada intento.
5. Dado un 401 o 403, un destino sin configurar o el circuito abierto, cuando se llama a `deliverAndRead`, entonces lanza `DeliveryUnavailableException` igual que `deliver`.
6. Dado un rechazo definitivo (cualquier otro 4xx), cuando se llama a `deliverAndRead`, entonces va a `failed_events` como en `deliver` y devuelve una entrega rechazada, sin objeto.
7. Dado `deliver`, cuando se llama después de este cambio, entonces se comporta exactamente igual: los tests de `shared/004` y de la auditoría siguen en verde sin cambiar sus aserciones.
8. Dada cualquier respuesta, cuando se registra en el log, entonces se escriben el código, el tamaño, el `eventId` y el `type`, nunca el contenido del cuerpo.
9. Dados `deliver` y `deliverAndRead` sobre el mismo destino, cuando uno abre el circuito, entonces el otro también lo ve: es el mismo circuito por destino.

## Contrato

Sin rutas nuevas en la API: es una interfaz Java de `shared.delivery`, la que usan los listeners de los módulos.

```java
public interface ServiceDeliveryClient {

    DeliveryResult deliver(String destination, EventEnvelope envelope);          // sin cambios

    /** Como deliver, y además devuelve la respuesta del 2xx leída como responseType. */
    <T> DeliveryReply<T> deliverAndRead(String destination, EventEnvelope envelope, Class<T> responseType);
}

/**
 * delivered true: 2xx con una respuesta que se ha podido leer, en body.
 * delivered false: rechazo definitivo o respuesta ilegible, ya guardado en failed_events; body es null.
 */
public record DeliveryReply<T>(boolean delivered, int statusCode, T body) {}
```

| Respuesta del servicio | `deliver` (hoy) | `deliverAndRead` |
|---|---|---|
| 2xx con un JSON legible | entregada | entregada, con `body` |
| 2xx ilegible (vacío, no JSON, no encaja, demasiado grande) | entregada | rechazada, a `failed_events` con su código 2xx |
| Otro 4xx definitivo | rechazada, a `failed_events` | igual |
| 408, 429, 5xx, red, tiempo | reintenta y lanza | igual |
| 401/403, sin configurar, circuito abierto | lanza | igual |

Configuración nueva, con su valor por defecto en `application.yml`:

| Propiedad | Por defecto | Uso |
|---|---|---|
| `urbanpulse.delivery.max-response-bytes` | `262144` (256 KiB) | Tamaño máximo de la respuesta que se lee. Por encima, se trata como ilegible |

## Eventos (ADR-0004)

- Publica: nada nuevo.
- Consume: nada nuevo. Lo usará el listener de `urbancontext` (P5) que consume `IncidentCreated`.

## Datos (ADR-0005)

Ninguna tabla ni columna nueva. `failed_events` guarda el código de la respuesta: una respuesta ilegible queda con su 2xx.

## Impacto en otros módulos

- **`urbancontext` (Juanjo):** es quien lo usa, desde su listener. Define el tipo de la respuesta en `urbancontext/014` y decide qué hace con una entrega rechazada (por ejemplo, guardar el contexto como no disponible, RF26).
- **`identity` (auditoría, José):** no cambia, sigue con `deliver`.

## Supuestos

- `[CONFIRMADO]` Juanjo (#402) y Fernando están de acuerdo con un método nuevo en el cliente común, sin cambiar `deliver`.
- `[CONFIRMADO]` El servicio es idempotente por `eventId` y repite la misma respuesta (criterio 2 de `urbancontext/014`). Si el monolito falla después de leerla, el reenvío obtiene el mismo contexto.
- `[INFERIDO]` Una respuesta ilegible es un fallo definitivo, no transitorio: repetir la misma petición daría la misma respuesta, y reintentarla sin fin llenaría el registro de eventos.
- `[INFERIDO]` 256 KiB basta para un contexto con sus activos cercanos, y protege de una respuesta enorme por error. Juanjo lo confirma con el tamaño real de una foto.
- `[INFERIDO]` El reenvío desde `/api/v1/failed-events` usa `deliver`, así que en un evento que necesitaba leer la respuesta solo vuelve a entregar: la foto no se guarda en el monolito. Para el contexto es aceptable (degradación controlada, RF26), y se dice en `urbancontext/014`. Queda registrado como deuda D-SH1 (`docs/specs/shared/deuda-tecnica.md`).

## Preguntas abiertas

- Juanjo: ¿256 KiB te vale, o tu foto puede ser más grande?
- Juanjo: ¿te vale que el reenvío manual desde `failed_events` no guarde la foto, o necesitas que también la lea?
