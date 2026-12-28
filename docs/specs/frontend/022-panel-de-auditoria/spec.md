---
estado: implementada        # borrador | aprobada | implementada
modulo: frontend        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF02, RF12, RF18]
autor: Jose Javier
fecha: 2026-12-27
---

# 022 · Panel de auditoría

## Objetivo

Que un auditor o un administrador vea en la web qué pasó con una incidencia, y cuánto y a qué ritmo se trabaja.

El servicio de auditoría ya responde a esas preguntas ([spec `lifecycle/024`](../../lifecycle/024-consultas-de-auditoria/spec.md)), pero ninguna pantalla se las hace. Issue [#206](https://github.com/josejavigb/urbanpulse-/issues/206), paso 5 del [DD-003](../../../design-docs/DD-003-servicio-auditoria.md).

## Alcance

- Incluye:
  - La pantalla `/audit-panel`, para `AUDITOR` y `ADMIN`, con dos partes: **Historia** e **Indicadores**.
  - Sus accesos: la cabecera del auditor y la página "Administración".
  - El paso del número de una incidencia a su historia, desde `/audit-logs`. Para eso, `GET /api/v1/audit-logs` devuelve también `incidentUuid`.
  - El reenvío de `/audit/api` al servicio en Vite, y los tipos generados de su contrato.
- Fuera de alcance:
  - Lo demás de `/audit-logs`: sigue leyendo de la aplicación, con los mismos filtros, hasta que se copien al servicio los datos anteriores.
  - El proxy de producción (nginx, [ADR-0022](../../../architecture/adrs/0022-separar-auditoria-y-datos-externos-en-servicios.md)).
  - Cambios en la API del servicio.
  - La caché de los indicadores ([#388](https://github.com/josejavigb/urbanpulse-/issues/388)).

## Decisiones de diseño

1. **La historia de una incidencia se abre desde un evento, o desde su número.**
   - **Problema:** el servicio solo conoce el UUID, y nadie se lo sabe de memoria.
   - **Desde un evento:** "Historia" lista los eventos que ha recibido el servicio, del más reciente al más antiguo. Cada evento de una incidencia tiene **"Ver su historia"**, que filtra la lista por su UUID. Es la misma lista y la misma ruta de la API, con un filtro más.
   - **Desde el número:** en `/audit-logs` ya se filtra por el número de la incidencia. Cada entrada con UUID tiene también "Ver su historia", que abre el panel. La aplicación ya guarda ese UUID en `audit_logs`: solo faltaba devolverlo.
   - **Con el UUID:** se puede pegar en el filtro.
   - **Se descarta** que la pantalla lea el detalle de la incidencia: al auditor le responde 404, y abrírselo le daría datos que no necesita (**mínimo privilegio**, por **seguridad**).
   - **Se descarta** que el servicio guarde el número: entre servicios, la incidencia se identifica solo por su UUID.

   Por qué es seguro devolver el UUID:
   - **Identifica, pero no autoriza.** Conocerlo no abre nada: el rol se comprueba en los dos servidores, en cada petición.
   - **Lo reciben los mismos roles** que ya leen el registro y el servicio: `AUDITOR` y `ADMIN`.
   - **Es compatible con la v1 de la API:** es un campo más en la respuesta, y quien no lo conozca lo ignora (**interoperabilidad**).
   - **Cada servicio sigue leyendo solo su base de datos** (**base de datos por servicio**). Quien une los dos datos es la web, con un enlace.
2. **El servidor calcula y la web pinta.** La web no suma, no saca medias y no decide qué cuenta. Solo da formato y escala el dibujo de las barras.
   - **Problema:** dos sitios que calculan acaban dando cifras distintas (**mantenibilidad**).
   - **Consecuencia:** "Actividad" se ve acción por acción, con un desplegable. El servicio no da el total de todas, y sumarlo aquí sería calcular.
   - Tampoco se valida el periodo en la web: lo hace el servicio, y la pantalla explica su respuesta.
3. **Cada gráfica es una tabla con barras.** Cada celda lleva su cifra y una barra en CSS.
   - Las cifras están siempre a la vista y un lector de pantalla las lee como una tabla. No hay que mantener por separado un dibujo y su alternativa.
   - **Se descarta** una librería de gráficas: es una dependencia más para barras sencillas (**coste**).
   - El componente, `BarTable`, va en `ui/`, para que otras pantallas lo puedan usar.
4. **Cada indicador hace su petición y tiene su estado.** Si uno falla, los demás se ven (**resiliencia**).
5. **"Servicio caído" se distingue de "error".** El servicio responde a todos sus errores en ProblemDetail, con un `code`. Una respuesta de error sin `code` la ha dado el proxy, porque el servicio no contesta. El cliente de la API ya la marca como `REQUEST_FAILED`: basta con darle su propio texto.
6. **Los filtros van en la URL**, como en `/audit-logs`: al recargar, compartir el enlace o volver a entrar tras caducar la sesión se ve lo mismo.
7. **Solo se pide la parte abierta.** Entrar en "Historia" no lanza las consultas de los indicadores, que son las más caras. El periodo inicial, 30 días, también las abarata (**rendimiento**).
8. **La ruta es `/audit-panel` y el proxy solo reenvía `/audit/api`.** Vite compara por el principio de la dirección: con `/audit` a secas también se llevaría `/audit-logs` y `/audit-panel`, y al recargarlas fallarían.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test, con la API simulada.

**Acceso**

1. Dado un `AUDITOR`, entonces su cabecera muestra "Auditoría" y "Panel", en ese orden, y "Panel" abre `/audit-panel`. Su inicio sigue siendo `/audit-logs`.
2. Dado un `ADMIN`, entonces "Administración" tiene una entrada "Panel de auditoría" que abre `/audit-panel`.
3. Dado un `CITIZEN`, `OPERATOR` o `TECHNICIAN`, cuando abre `/audit-panel`, entonces ve "Acceso denegado" y no se hace ninguna petición al servicio. Si el servicio responde 403, se ve "No tienes permiso." y la sesión sigue abierta.
4. Dada la pantalla abierta, entonces dice siempre que solo cuenta lo que ha recibido el servicio de auditoría, que puede ir unos segundos por detrás y que lo anterior está en "Auditoría", con un enlace a `/audit-logs`.

**Historia**

5. Dados eventos en el servicio, cuando se abre "Historia", entonces salen los 20 más recientes en el orden del servicio. Cada uno muestra la acción, la fecha y hora de Madrid, y quién la hizo.
6. Dado un evento, entonces quién lo hizo se muestra así:

   | Actor | Texto |
   |---|---|
   | Con nombre | El nombre y su rol: "Ana Ruiz · Operador" |
   | Sin nombre | El rol y el id: "Ciudadano 42". Con un rol desconocido, "Usuario 42" |
   | Nulo | "Sistema" |

7. Dado un evento con cambio de estado, entonces se ven los dos estados en texto: "Asignada → En curso". Sin cambio de estado, no aparece nada.
8. Dado un evento con texto, entonces se ve su texto. Si se borró, "Texto eliminado". Si nunca lo tuvo, nada.
9. Dado un evento con `incidentUuid`, cuando se pulsa "Ver su historia", entonces se piden solo los eventos de ese UUID, sin los demás filtros, y la pantalla dice de qué incidencia es la historia. "Atrás" vuelve a la lista anterior. Un evento sin incidencia no tiene ese botón.
10. Dados los filtros UUID, tipo de recurso, acción, desde y hasta, cuando se aplican, entonces la petición los lleva todos y la lista empieza de nuevo. "Desde" y "Hasta" son días de Madrid, los dos incluidos. "Limpiar" los quita.
11. Dado un evento con actor, cuando se pulsa "Ver solo sus acciones", entonces la lista se queda con las de esa persona, junto a los filtros que hubiera, y se puede quitar.
12. Dado que hay más páginas, cuando se pulsa "Cargar más", entonces las siguientes se añaden al final. En la última, el botón desaparece. Si falla, lo ya cargado se conserva y se puede repetir.
13. Dado que se cambian los filtros mientras carga una página anterior, entonces la respuesta antigua no se mezcla con la lista nueva.
14. Dado un UUID mal escrito, entonces el 400 del servicio se explica: "No se ha podido leer la búsqueda. Revisa el UUID." Con las fechas al revés, el 422 también: "Revisa las fechas. "Desde" no puede ser posterior a "Hasta"."

**Indicadores**

15. Dada la parte "Indicadores" sin periodo en la URL, entonces se piden los últimos 30 días, hoy incluido y en hora de Madrid, agrupados por semana.
16. Dado un periodo o una agrupación nuevos, cuando se aplican, entonces se vuelven a pedir los cuatro indicadores. `groupBy` solo va en los dos que lo admiten.
17. Dada una respuesta de actividad, entonces se elige una acción de las que trae y se ve su tabla por día o por semana, con las cifras del servicio.
18. Dada una respuesta de tiempo en cada estado, entonces cada estado muestra la mediana, el p90 y cuántos periodos son. Las horas van con dos decimales como mucho. La pantalla explica que nueve de cada diez periodos duran el p90 o menos, y que solo cuentan los terminados.
19. Dada una respuesta de actividad por persona, entonces hay una fila por persona, con su nombre, su rol y su número de acciones, y "Cargar más" si hay más páginas. Sin nombre, "Usuario" y su id.
20. Dada una respuesta de reabiertas y rechazadas, entonces cada día o semana muestra las dos cifras. La pantalla dice que cuenta acciones, no incidencias distintas.
21. Dada cualquiera de las cuatro tablas, entonces cada barra tiene su cifra escrita al lado, y la barra no se anuncia al lector de pantalla.
22. Dado un 422 por el periodo, entonces se explica una sola vez, junto a las fechas: "Revisa el periodo. Hacen falta las dos fechas, en orden y con 366 días como mucho."

**Estados** (en la lista y en cada indicador)

23. Dada una petición en curso, entonces se ve "Cargando…".
24. Dada una respuesta vacía, entonces se ve "No hay eventos con estos filtros." o "No hay datos en este periodo.", nunca un error.
25. Dado un error con `code`, entonces se ve su texto y "Reintentar", que repite solo esa petición.
26. Dado el servicio caído (un error sin `code`), entonces se ve "El servicio de auditoría no responde." con "Reintentar".
27. Dado un indicador que falla, entonces los otros tres muestran sus datos.
28. Dado un 401, entonces la sesión caduca, como en el resto de la web, y al volver a entrar se recupera la misma dirección con sus filtros.

**Conexión**

29. Dada una petición a `/audit/api/v1/...`, entonces Vite la lleva al servicio como `/api/v1/...`. `/audit-logs` y `/audit-panel` no se reenvían.
30. Dado el contrato `services/audit/docs/openapi.json`, entonces los tipos se generan antes de cada `dev`, `build` y `test`, también en la imagen de Docker, y ninguno se escribe a mano.

**Guía visual**

31. Dada la pantalla a 320, 390, 768 y 1366 px, en los dos temas, entonces no hay desplazamiento horizontal de la página, todo se maneja con teclado y lo que se toca mide al menos 48 px. Se comprueba a mano.

**Desde el número de una incidencia**

32. Dada una entrada de `GET /api/v1/audit-logs`, entonces trae exactamente los campos de antes más `incidentUuid`, que es nulo si la entrada no lo tiene. Los permisos no cambian: 401 sin token y 403 con otro rol.
33. Dado un `AUDITOR` o un `ADMIN` en `/audit-logs`, entonces cada entrada con `incidentUuid` tiene "Ver su historia", que abre `/audit-panel` con ese UUID. Las que no lo tienen no muestran el botón.
34. Dado el filtro de `/audit-logs` por el número de una incidencia, cuando se pulsa "Ver su historia", entonces se ve su historia, y "Atrás" vuelve al registro con su filtro.
35. Dada una dirección con un identificador que no es un UUID, entonces se ve el mensaje del criterio 14 y la pantalla sigue funcionando: se puede corregir el filtro.
36. Dada cualquier petición del panel, también con el servicio caído, entonces ningún código nuevo escribe el UUID en los logs del servidor ni en la consola del navegador. El proxy de Vite escribe la dirección de cada petición que falla: en `/audit/api`, sin sus parámetros.

**Tablas largas**

37. Dadas las tablas por periodo ("Actividad" y "Reabiertas y rechazadas") con filas por debajo de lo visible, entonces su borde inferior muestra "Más filas ↓" hasta llegar al final. "Actividad por persona" y "Tiempo en cada estado" enseñan todas sus filas, sin altura máxima.

## Contrato (ADR-0008)

**Aplicación:** `GET /api/v1/audit-logs` devuelve un campo más. No cambian los filtros, los errores ni los permisos, y no hace falta migración.

```java
record AuditLogEntryResponse(Long id, Instant occurredAt, Long actorId, String actorName, String action,
                             String resourceType, Long resourceId, String detail, UUID incidentUuid) {}
```

**Servicio de auditoría:** no cambia. La web usa sus rutas con el prefijo que quita el proxy:

| Ruta (`GET`) | Parámetros que envía la web | Dónde |
|---|---|---|
| `/audit/api/v1/audit-events` | `incidentUuid`, `resourceType`, `type`, `actorId`, `from`, `to`, `pageToken` | Historia |
| `/audit/api/v1/audit-stats/activity` | `from`, `to`, `groupBy` | Actividad |
| `/audit/api/v1/audit-stats/state-durations` | `from`, `to` | Tiempo en cada estado |
| `/audit/api/v1/audit-stats/staff-activity` | `from`, `to`, `pageToken` | Actividad por persona |
| `/audit/api/v1/audit-stats/reopened-rejected` | `from`, `to`, `groupBy` | Reabiertas y rechazadas |

En los eventos, `from` y `to` son instantes y `to` no se incluye. La web convierte los días con `startOfMadridDay`, la función que ya usa `/audit-logs`. En los indicadores se envían los días tal cual.

**Ruta de la web:** `/audit-panel`, para `AUDITOR` y `ADMIN`, de P3. La parte abierta va en `view`: sin él, "Historia"; con `view=indicators`, "Indicadores". Al cambiar de parte no se arrastran los filtros de la otra.

**Configuración:** `AUDIT_PROXY_TARGET`, la dirección del servicio para Vite. Por defecto, `http://localhost:8082`, el puerto que ya publica Docker Compose. En su contenedor, `http://audit-service:8080`.

## Eventos (ADR-0004)

Ninguno. La auditoría llega al servicio después de cada acción, así que el panel tiene **consistencia eventual**: lo avisa el criterio 4.

## Datos (ADR-0005)

Ninguno. La web tampoco guarda nada: los filtros están en la URL.

**Qué periodos no cubre el panel:**

| Periodo | Qué falta |
|---|---|
| Antes de activar el envío al servicio | Todo. Está en `/audit-logs` |
| Con `URBANPULSE_AUDIT_MODE=local` | Todo lo de ese tiempo. Está en `/audit-logs` |
| Una incidencia anterior al envío | Los tiempos en estados que empezaron antes |

La tabla se revisa cuando se copien los datos anteriores.

## Impacto en otros módulos

- **`identity` (P1), servidor:** `AuditLogEntryResponse` gana `incidentUuid`, y se regenera `docs/api/openapi.json`.
- **`identity` (P1), web:** `/audit-logs` gana "Ver su historia". Además, una entrada en la página "Administración" y otra en la cabecera del auditor. La función que comprueba un día, `isDay`, pasa de `AuditLogPage.tsx` a `auditDates.ts` para usarla en las dos pantallas.
- **Specs con nota con fecha:** la tabla de rutas y las cabeceras de [`frontend/001`](../001-base-del-frontend/spec.md), los criterios 2 y 12 de [`frontend/019`](../019-acceso-del-auditor/spec.md), porque el auditor gana una pantalla, y la respuesta de [`identity/008`](../../identity/008-registro-de-auditoria/spec.md).
- **DD-003 (7.2), con nota con fecha:** el UUID no sale del detalle de la incidencia, sino del registro de la aplicación.
- **C4:** la relación de la web con el servicio deja de ser `Futuro`.
- **Despliegue:** `docs/deployment.md` avisa de lo que el nginx de producción no debe guardar en sus logs.
- **Docker:** la imagen del frontend copia también el contrato del servicio. Sin él, no compila.

## Supuestos

- `[CONFIRMADO]` Leen `AUDITOR` y `ADMIN`. Lo decide el servicio en cada petición; ocultar la pantalla es solo comodidad.
- `[CONFIRMADO]` `audit_logs` ya guarda el UUID de la incidencia (spec [`shared/005`](../../shared/005-auditable-action-ampliada/spec.md)). Las entradas anteriores a ese cambio no lo tienen.
- `[CONFIRMADO]` Buscar por número entra en esta spec, y "Actividad" se ve acción por acción.
- `[CONFIRMADO]` El proxy quita `/audit`, como dicen el DD-001 y el DD-003.
- `[INFERIDO]` El auditor sigue empezando en `/audit-logs`, que es donde está todo el registro.
- `[INFERIDO]` El periodo inicial son 30 días y se agrupa por semana: unas cinco filas por tabla.
- `[INFERIDO]` Las filas salen en el orden del servicio, también los estados.

## Riesgos

- **El UUID en los logs del proxy de producción.** Va en los parámetros de la dirección, y nginx los guarda por defecto en su log de accesos. El DD-001 (7.5) no permite UUID de incidencias en los logs, así que esa configuración debe guardar la ruta sin los parámetros. Lo recuerda [deployment.md](../../../deployment.md#antes-de-desplegar-fuera-de-local).
- **Una historia vacía desde `/audit-logs`.** La aplicación tiene entradas que el servicio nunca recibió. El aviso del criterio 4 explica por qué, y enlaza de vuelta.

## Preguntas abiertas

Ninguna.
