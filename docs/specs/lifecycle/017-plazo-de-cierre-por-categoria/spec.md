---
estado: implementada    # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF12, RF14, RF18]
autor: Jose Javier
fecha: 2026-12-08
---

# 017 · Plazo de cierre automático por categoría

Issue: #227 · Depende de la spec `lifecycle/006` (cierre automático, implementada), de `lifecycle/003` y `lifecycle/005` (avisos y correo, implementadas) · Sigue el modelo de la spec `lifecycle/012` (tabla de `lifecycle` por `categoryId`, rutas `ADMIN`, auditoría, bloqueo consultivo y pantalla en `/admin`) · Cierra la deuda D-L16

> **Nota (2026-12-26):** la spec [`lifecycle/023`](../023-que-ve-y-que-puede-hacer-cada-rol/spec.md) cambia el criterio 1. La respuesta no lleva `updatedBy` ni `updatedAt`. Lo demás de esta spec no cambia.

> **Nota (2026-12-29):** la spec [`lifecycle/029`](../029-avisar-a-todos-los-reportantes/spec.md) cambia la decisión 8. El aviso previo al cierre llega a cada ciudadano que la reportó, con su propio reporte.

## Objetivo

Que el `ADMIN` pueda dar a cada categoría su propio plazo de cierre automático, y que el ciudadano reciba un aviso antes de que su incidencia resuelta se cierre sola, para que sepa que todavía puede reabrirla (RF12, RF14).

## Por qué hace falta ahora

La spec `lifecycle/006` cierra todas las incidencias resueltas con un plazo único (`urbanpulse.lifecycle.auto-close-days`, 7 días) y sin avisar antes. Lo dejó como deuda D-L16: un bache tapado y una farola cambiada no necesitan el mismo tiempo de comprobación, y el ciudadano no sabe que le quedan pocos días para reabrir. La issue #227 pide las dos cosas.

## Origen de cada requisito

- **[Apuntes]** (enunciado y apuntes de la asignatura): el cierre de las incidencias resueltas (RF12), los avisos al ciudadano (RF14) y la auditoría de los cambios relevantes (RF18); "la solución más sencilla que cumpla los atributos de calidad medidos" (RC-01 del DD-001); toda lectura masiva paginada o un catálogo cerrado con su tamaño documentado (RQ-05 del DD-001); y los umbrales son propuestas hasta que se midan (DD-007).
- **[Proyecto]** (reglas de `AGENTS.md`, ADR y specs anteriores): la regla vive en `lifecycle` y referencia la categoría por id (ADR-0003); migración Flyway nueva (ADR-0005); rutas, 201/200, ProblemDetail y OpenAPI (ADR-0008); roles en el servicio con `requireAnyRole` (spec `identity/005`); auditoría con `shared.AuditableAction` (spec `identity/008`); el modelo de la spec `lifecycle/012`; los avisos idempotentes por `event_key` (spec `lifecycle/003`) y el correo (spec `lifecycle/005`, ADR-0013); sin índices nuevos salvo medición; tests de `AGENTS.md` (ADR-0011).

Cada decisión de abajo lleva la marca de dónde sale.

## Alcance

- Incluye:
  - La entidad `AutoCloseDeadline` de `lifecycle` y su tabla `auto_close_deadlines`: un plazo en días por categoría como mucho.
  - Rutas propias de `lifecycle` para que el `ADMIN` liste, fije y quite plazos, solo de categorías activas al fijarlos.
  - El cierre automático usa el plazo de la categoría de cada incidencia o, si no tiene, el general de la spec 006.
  - Un aviso al ciudadano antes del cierre automático, una vez por resolución, por el canal de avisos que ya existe (en la app y, si lo tiene activo, por correo).
  - La auditoría (RF18) de los cambios de plazo.
  - En el frontend, la pantalla "Plazo de cierre" (`/admin/auto-close-deadlines`, solo `ADMIN`), como la de "Prioridad sugerida": cada categoría activa con su plazo o "Plazo general (7 días)", y fijarlo, cambiarlo y quitarlo. Los plazos de una categoría dada de baja aparecen también, marcados "Inactiva" y solo con "Quitar".
  - En el frontend, los textos de las acciones de auditoría nuevas en `auditActions` y el acceso en `/admin`.
  - Cerrar la D-L16, en la fase de build.
- Fuera de alcance:
  - Cambiar el plazo general: sigue siendo la propiedad de la spec 006, sin pantalla ni endpoint.
  - Plazos por otros criterios (departamento, distrito, prioridad).
  - Avisos a otros destinatarios (personal) o más de un aviso por resolución.
  - Mostrar en el detalle de la incidencia cuándo se cerrará sola.
  - Lanzar la tarea a mano, o cambiar su hora (`auto-close-cron` sigue igual).
  - Cambiar las rutas `/categories` o la entidad `Category` de `identity`.
  - Índices nuevos, salvo que la medición los pida (decisión 12).

## Decisiones de diseño

1. **El plazo vive en `lifecycle`, no en la categoría.** [Proyecto: ADR-0003 y spec 012, decisión 1] Es una regla del ciclo de vida, no un dato del catálogo; guardarlo en `Category` cambiaría una entidad de `identity` (la alternativa descartada en la issue). Se referencia por `categoryId`, sin clave ajena.
2. **Un plazo por categoría, en días enteros, de 3 a 90.** [Proyecto, decidido en la revisión de la PR #330] El mínimo de 3 deja al menos un día entre la resolución y el aviso, que sale 2 días antes del cierre (decisión 8). El máximo de 90 (un trimestre) evita incidencias resueltas abiertas durante meses, que retrasan su `closedAt` y las estadísticas por periodo. El general de la spec 006 (7) queda dentro del rango, pero no se valida aquí: su propiedad no cambia.
3. **`PUT` crea o sustituye, `DELETE` quita.** [Proyecto: spec 012, decisión 2; ADR-0008] `PUT` responde 201 con `Location` a la misma ruta si la categoría no tenía plazo, y 200 si lo sustituye o ya era el mismo; es idempotente. `DELETE` responde 204 y deja la categoría con el plazo general; sin plazo propio, 404. Sin historial propio: los cambios quedan en la auditoría (decisión 7).
4. **Solo se fija para una categoría activa** [Proyecto: spec 012, decisión 3] (`CatalogService.categoryExists`); si no, 422 `INVALID_CATEGORY`, reutilizando `incidents.InvalidCategoryException`, como la 012. Quitarlo no comprueba la categoría, para poder limpiar el de una dada de baja.
5. **Un plazo ya fijado sigue valiendo si la categoría se da de baja.** [Proyecto: spec 012, decisión 4] Las incidencias antiguas conservan su categoría inactiva y siguen resolviéndose y cerrándose. El `ADMIN` puede quitarlo.
6. **Solo el `ADMIN` lista y gestiona los plazos** (`requireAnyRole(Role.ADMIN)`). [Proyecto: spec `identity/005`, criterio de la issue] El resto de roles, 403 `FORBIDDEN`, también el `AUDITOR` (spec `identity/013`, #320): no hereda permisos (ADR-0021) y no está en la lista. La pantalla, solo para `ADMIN` en el guardia de rutas; el resto ve el aviso "Acceso denegado" de la spec `frontend/019`.
7. **Auditoría (RF18) con `shared.AuditableAction`**, dentro de la transacción y solo si algo cambia. [Apuntes: RF18; Proyecto: spec 012, decisión 8] Tipo `CATEGORY` y el id de la categoría:
   - `AUTO_CLOSE_DEADLINE_SET`: "plazo general → 15 días" o "10 días → 15 días". Fijar el mismo que ya tiene responde 200 y no audita.
   - `AUTO_CLOSE_DEADLINE_REMOVED`: "15 días → plazo general".
8. **El aviso previo entra en esta spec.** [Apuntes: RF14; Proyecto: criterio de la issue #227] Justificación: la issue lo pone como criterio de aceptación y la D-L16 es una sola deuda con las dos partes; dejarlo fuera la cerraría a medias y obligaría a otra spec que toca la misma tarea. Y es barato: reutiliza sin cambiarlos la tabla de avisos, su clave única (`event_key`, `recipient_id`) con `insertIfAbsent` y el encolado del correo (`NotificationCreated`) de las specs 003 y 005. No hay tabla, endpoint ni pantalla nuevos para el aviso: la pantalla de avisos y el correo ya muestran su texto.
   - **Cuándo:** la misma tarea diaria de la spec 006, antes de cerrar, avisa de las incidencias a las que les quedan `urbanpulse.lifecycle.auto-close-warning-days` días o menos (2 por defecto, decidido en la revisión de la PR #330) y que todavía no toca cerrar en esa ejecución. Si a una ya le toca cerrarse, se cierra sin aviso (decisión 10).
   - **A quién:** a quien la reportó (`reporterId`), por el mismo camino que el resto de avisos: en la app y, si tiene el correo activo (spec 005), también por correo.
   - **Una sola vez por resolución (idempotente):** la clave es `AutoCloseWarning:<id del StatusChange a RESOLVED>`. Si la tarea corre dos veces, o en dos instancias (D-L15), la segunda inserción no hace nada y no se envía otro correo. Si el ciudadano la reabre y se vuelve a resolver, es otra resolución y otro plazo: recibe otro aviso.
   - **Texto:** "Tu incidencia «{título}» se cerrará automáticamente dentro de {N} días. Si quieres, confírmala o reábrela antes." (o "dentro de 1 día"), con `N` los días que faltan según el plazo vigente, redondeados hacia arriba. "Confírmala" remite a `:confirm` (spec `lifecycle/016`, #329, ya integrada) y "reábrela" a `:reopen`. Va en `NotificationMessages`, como los demás.
   - **Sin bloqueo:** el aviso no bloquea la incidencia ni cambia su estado; se guarda en su propia transacción. Justo antes de guardarlo vuelve a comprobar que la incidencia sigue resuelta (su último cambio es ese mismo `RESOLVED`); sin bloqueo queda una ventana de milisegundos, aceptada porque el aviso no cambia el estado. Si falla, se registra en el log con el id de la incidencia y la tarea sigue (como el cierre, spec 006, decisión 5); al día siguiente se vuelve a intentar.
9. **Cómo elige la tarea el plazo de cada incidencia.** [Proyecto: spec 006, decisión 4; ADR-0003] `status_changes` no tiene la categoría, y `lifecycle` no lee tablas de `incidents`. La tarea:
   1. Lee al empezar todos los plazos por categoría (tabla pequeña, decenas de filas) y el general.
   2. Busca las candidatas con la consulta de la spec 006, con el corte del plazo más corto en vigor menos los días de aviso (sin bajar de 0): así entran todas las que pueden necesitar aviso o cierre. **No se pagina:** los umbrales de la decisión 12 se cumplen (655 ms la consulta y 24 s la tarea, con 2.118 candidatas). La lista solo lleva ids: 76.591 en el peor caso medido, menos de 1 MB de datos. El `findById` de cada candidata hace falta porque `lifecycle` no lee tablas de `incidents` (ADR-0003), y es una lectura por clave primaria. Paginar no reduce lo que cuesta, que son los cierres; el atraso que puede dejar acortar un plazo es la deuda [D-L23](../deuda-tecnica.md).
   3. Para cada candidata, lee su categoría, título y dueño con `IncidentService.findById` (sin bloqueo), calcula su plazo (el de su categoría o el general) y decide: cerrar si su `RESOLVED` es anterior a `ahora − plazo`; avisar si es anterior a `ahora − (plazo − días de aviso)`; si no, nada.
   4. El cierre sigue siendo `StatusChangeService.closeResolvedByDeadline`, con su bloqueo y su segunda comprobación (spec 006, decisión 5 y criterio 11), con el corte y los días del plazo de esa incidencia. El texto del historial dice los días que se aplicaron.
   La categoría de una incidencia no cambia después de crearla (supuesto 1 de la spec 012), así que leerla sin bloqueo basta.
10. **Las incidencias que ya están en `RESOLVED` usan el plazo vigente al comprobar.** [Proyecto, decidido en la revisión de la PR #330] El plazo no se guarda en la incidencia: cada ejecución lo calcula desde el instante del `RESOLVED` y la regla de ese momento. Justificación: es lo más sencillo (sin columna, sin migración de datos, sin copiar el plazo en cada resolución), el cambio del `ADMIN` se nota en la siguiente ejecución y por igual en todas, y no hay que explicar dos plazos para la misma categoría. Consecuencias, aceptadas:
    - Alargar el plazo: las resueltas siguen abiertas más tiempo. Si ya tenían el aviso, se cierran más tarde de lo anunciado (nunca antes).
    - Acortarlo: las que ya superan el plazo nuevo se cierran en la siguiente ejecución, aunque no hayan recibido aviso. Las demás reciben el aviso cuando entren en la ventana.
    - Al desplegar esta spec: las resueltas que ya superan su plazo se cierran en la primera ejecución sin aviso, como hoy; las que están en la ventana reciben el aviso.

    Se descarta cerrar solo las que ya tienen aviso: obligaría a la tarea a leer los avisos y retrasaría un día el cierre de las que no lo tienen. Que una incidencia pueda cerrarse sin aviso al acortar el plazo o al desplegar es una consecuencia aceptada y queda escrita aquí a propósito.
11. **Fijar y quitar se serializan por categoría** con un bloqueo consultivo de PostgreSQL (`pg_advisory_xact_lock`, con el nombre de la tabla y el id de la categoría como claves, los dos con `hashtext` para admitir cualquier id). [Proyecto: spec 012, decisión 13] Dos administradores a la vez sobre la misma categoría no dan 500 por la clave primaria: el segundo espera y ve lo que guardó el primero. La tarea no toma el bloqueo: lee los plazos una vez al empezar, y un cambio a mitad de ejecución vale en la siguiente.
12. **Sin índices nuevos salvo medición; el cierre automático sí se mide con 1.000.000.** [Apuntes: DD-007, umbrales hasta medir; Proyecto: regla de índices y umbrales decididos en la PR #330] `auto_close_deadlines` se lee entera (decenas de filas) y por su clave primaria. Lo que cambia de carga es la tarea: con un plazo por categoría más corto que el general, el corte de candidatas baja (decisión 9) y cada candidata añade una lectura de la incidencia por clave primaria. La consulta de candidatas (subconsulta `not exists` sobre `status_changes`) no se midió en la spec 006. Cómo se mide, en la fase de build:
    - La plantilla de 1.000.000 generada con los datos de la versión 2 de `scripts/volume-data` (`generate --size 1000000`) y `restore 1000000` en `urbanpulse_bench`, con un plazo de 3 días en una categoría y el general de 7.
    - `EXPLAIN (ANALYZE, BUFFERS)` de la consulta de candidatas (el SQL que genera Hibernate) con el corte del caso peor: `ahora − (3 − 2) días`. Una de calentamiento y la mediana de tres, como `explain.mjs`.
    - El número de candidatas con ese corte, y la duración de una ejecución de `closeExpired` contra esa base (línea de log de la tarea), en dos estados:
      - **Día a día**, al que se aplica el umbral de la tarea: la base con las resueltas que superan el plazo general antes del día anterior ya cerradas, como queda cuando la tarea corre cada noche. Es la carga real de una ejecución.
      - **Primer despliegue con atrasos**: la base recién restaurada. La plantilla no trae cierres automáticos, así que todas las resueltas de hace semanas tocan a la vez. Se mide y se anota como coste de una sola vez, pero no se le aplica el umbral: lo domina el cierre de cada incidencia (el mismo camino de la spec 006), que no cambian ni la lectura por páginas ni un índice.
    - Resultados en `medicion.md` de esta carpeta.
    - **Umbrales:** la consulta de candidatas por debajo de **2 s** (mediana de tres) y la ejecución completa de `closeExpired` del día a día por debajo de **5 minutos**. Se cumplen los dos, así que no hay lectura por páginas (decisión 9) ni índice nuevo.
    - **A qué ejecución se aplican:** los valores (2 s y 5 minutos) se fijaron antes de medir; aplicar los 5 minutos solo al día a día se decidió después de la primera medición, que dio 23 minutos con la base recién restaurada. Ese coste lo pone el cierre de cada incidencia (unas 54 por segundo, por el camino de la spec 006), no la selección. Y solo se da una vez, porque después la tarea corre cada noche.
    - **Sin umbral al acortar un plazo:** la ejecución que sigue a acortar el plazo de una categoría grande también puede tener un atraso de cierres; queda como deuda [D-L23](../deuda-tecnica.md), que cierra la [spec 021](../021-maximo-de-cierres-por-ejecucion/spec.md) con un máximo de cierres por ejecución.
    - **De dónde salen:** el DD-007 no fija SLO para tareas en segundo plano ni para la duración de una consulta. Sus SLO (sección 7.2) son de operaciones HTTP (lecturas, mapa, escrituras e inicio de sesión), del tiempo de espera de una conexión del pool y de la antigüedad del outbox; y su Q-5 descarta expresamente un SLO de tiempo por consulta (el p50 ≤ 80 ms del temario). Los SLO HTTP no aplican: la tarea no atiende ninguna petición. Por eso los umbrales son del proyecto, decididos en la revisión de la PR #330: la tarea corre de madrugada, una vez al día, y no bloquea las incidencias que no cierra, así que basta con que no se acerque a la siguiente ejecución ni ocupe una conexión del pool durante mucho tiempo; 2 s para la consulta deja margen sobre el SLO de lecturas (p99 ≤ 1 s) sin exigirle el de una petición.
13. **El listado no se pagina y lleva el plazo general.** [Apuntes: RQ-05; Proyecto: spec 012, y envoltorio decidido en la revisión de la PR #330] Tiene como mucho una fila por categoría, un catálogo cerrado de decenas, como `GET /categories`. La respuesta incluye `defaultDays` (el general) para que la pantalla muestre "Plazo general (7 días)" sin otra ruta. Es la única diferencia de forma con el listado de la 012, que devolvía una lista sin envoltorio; se prefiere a una ruta aparte para el plazo general porque la pantalla lo carga todo con una sola llamada.
14. **La pantalla reutiliza lo mismo que "Prioridad sugerida".** [Proyecto: spec 012, decisión 14, con permiso de Nacho en la #302] `listCatalog<Category>('categories')` y `Category` de `features/identity/admin/adminApi.ts`, `LoadState` de `features/identity/admin/CatalogPageState.tsx` y los estilos de `admin.css`, sin cambiarlos. Su cliente propio solo tiene las tres llamadas de `/auto-close-deadlines`.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test. Backend: unitarios de los servicios y de la tarea (con `Clock` inyectado), web de los controladores (códigos, ProblemDetail, 401/403) e integración con Testcontainers (`postgres:16`). Frontend: Vitest + Testing Library con la API simulada con MSW.

### Gestión de plazos (`ADMIN`)

1. Dado una categoría activa sin plazo, cuando un `ADMIN` fija 15 días, entonces responde 201 con `Location` a `/api/v1/auto-close-deadlines/{categoryId}` y con `categoryId`, `days = 15`, `updatedBy` y `updatedAt`, el plazo queda guardado y se publica `AUTO_CLOSE_DEADLINE_SET` con "plazo general → 15 días". *Unitario, web e integración.*
2. Dado una categoría con plazo de 10 días, cuando un `ADMIN` fija 15, entonces responde 200 (sin `Location`), queda en 15 y se audita "10 días → 15 días". Si fija otra vez 15, responde 200 y no se audita nada. *Unitario, web e integración.*
3. Dado una categoría inactiva o que no existe, cuando un `ADMIN` fija un plazo, entonces responde 422 `INVALID_CATEGORY` y no se guarda ni se audita nada. *Unitario y web.*
4. Dado una petición sin `days`, o con `days` menor que 3 o mayor que 90, responde 422 `VALIDATION_ERROR` con el campo en `errors[]`; con `days` que no es un número entero, o un `categoryId` que no es un número, 400 `MALFORMED_REQUEST`. *Web.*
5. Dado una categoría con plazo, cuando un `ADMIN` lo quita, entonces responde 204, la categoría vuelve al plazo general y se publica `AUTO_CLOSE_DEADLINE_REMOVED` con "15 días → plazo general", aunque la categoría esté inactiva. Dado una categoría sin plazo, responde 404 `AUTO_CLOSE_DEADLINE_NOT_FOUND`. *Unitario, web e integración.*
6. Dado varios plazos, cuando un `ADMIN` los lista, entonces recibe `defaultDays` con el plazo general y todos los plazos, ordenados por `categoryId`. *Web e integración.*
7. Dado un usuario sin sesión, cuando lista, fija o quita un plazo, entonces responde 401. Dado un `OPERATOR`, un `TECHNICIAN`, un `CITIZEN` o un `AUDITOR`, responde 403 `FORBIDDEN`. En ningún caso cambia nada. *Web y unitario.*
8. Dado dos administradores que fijan a la vez el plazo de una categoría sin plazo, cuando terminan, entonces ninguno recibe 500, uno obtiene 201 y el otro 200, y queda el valor del segundo. *Integración.*

### Cierre automático con el plazo de la categoría

9. Dado una incidencia de una categoría con plazo de 3 días, resuelta hace 4, cuando se ejecuta la tarea, entonces se cierra con actor nulo, como en la spec 006, y el motivo del historial dice "3 días". *Unitario e integración.*
10. Dado una incidencia de una categoría con plazo de 15 días, resuelta hace 10 (más que el general de 7), cuando se ejecuta la tarea, entonces no se cierra. *Unitario e integración.*
11. Dado una incidencia sin categoría, o de una categoría sin plazo propio, cuando se ejecuta la tarea, entonces se aplica el plazo general (`urbanpulse.lifecycle.auto-close-days`), como en la spec 006. *Unitario e integración.*
12. Dado una incidencia de una categoría dada de baja que conserva su plazo, cuando se ejecuta la tarea, entonces se aplica ese plazo. *Unitario.*
13. Dado una incidencia resuelta hace 10 días en una categoría con plazo de 15, cuando el `ADMIN` lo baja a 5 y se ejecuta la tarea, entonces se cierra (plazo vigente al comprobar, decisión 10). Y al revés: resuelta hace 10 con plazo de 7, si el `ADMIN` lo sube a 15 antes de la ejecución, no se cierra. *Integración.*
14. Los criterios de la spec 006 siguen cumpliéndose (reabierta, 409 ignorado, fallo de una que no detiene a las demás, dos ejecuciones seguidas, reabierta y resuelta a mitad de ejecución): sus tests siguen en verde sin cambiarlos salvo en lo que pida el constructor nuevo. *Los de la spec 006.*

### Aviso antes del cierre

15. Dado una incidencia con plazo de 7 días, resuelta hace 5 y medio (le quedan menos de 2), cuando se ejecuta la tarea, entonces su dueño tiene un aviso nuevo con el texto de la decisión 8 ("dentro de 2 días" y "confírmala o reábrela") y la incidencia sigue en `RESOLVED`. *Unitario e integración.*
16. Dado esa misma incidencia, cuando la tarea se ejecuta otra vez (o la ejecutan dos instancias), entonces no se crea un segundo aviso ni se envía un segundo correo. *Integración.*
17. Dado una incidencia resuelta hace 3 días con plazo de 7 (le quedan más de 2), cuando se ejecuta la tarea, entonces no hay aviso. *Unitario.*
18. Dado una incidencia que ya toca cerrar en esta ejecución, cuando se ejecuta la tarea, entonces se cierra y no recibe el aviso previo (solo el de "cerrada" de la spec 003). *Unitario e integración.*
19. Dado una incidencia avisada que se reabre y se vuelve a resolver, cuando vuelve a entrar en la ventana de aviso, entonces recibe un aviso nuevo (otra resolución, otra clave). *Integración.*
20. Dado un dueño con el correo activo (spec 005), cuando se crea el aviso, entonces nace en `PENDING` y se envía por correo una sola vez; sin el correo activo, solo en la app. *Integración, con `JavaMailSender` simulado.*
21. Dado que crear el aviso de una incidencia falla, cuando se ejecuta la tarea, entonces las demás se avisan y cierran igualmente y el fallo queda en el log con el id de la incidencia. *Unitario.*
22. Dado `urbanpulse.lifecycle.auto-close-warning-days` con otro valor, cuando se ejecuta la tarea, entonces la ventana de aviso cambia en consecuencia; con un valor negativo, la aplicación no arranca (como `auto-close-days`). *Unitario e integración.*

### Medición

23. Dado la base de 1.000.000 de incidencias, cuando se mide la tarea como dice la decisión 12, entonces `medicion.md` recoge el plan, la mediana, el número de candidatas y la duración de las dos ejecuciones (día a día y primer despliegue con atrasos), y se cumplen los umbrales (la duración, en la del día a día), sin paginar las candidatas (decisión 9) ni añadir índices. *Medición manual, en la fase de build.*

### Frontend (pantalla "Plazo de cierre" en `/admin`, Vitest + Testing Library + MSW)

24. Dado un `ADMIN` en `/admin/auto-close-deadlines`, cuando carga, entonces ve cada categoría activa (`GET /api/v1/categories?includeInactive=true`) con su plazo ("15 días") o "Plazo general (7 días)" (`GET /api/v1/auto-close-deadlines`). Un plazo de una categoría dada de baja aparece con su nombre y "Inactiva", solo con "Quitar".
25. Dado una categoría sin plazo, cuando el `ADMIN` escribe 15 y lo fija, entonces se envía `PUT /api/v1/auto-close-deadlines/{categoryId}` con `days = 15`, la lista lo muestra y sale un aviso de éxito. Dado una categoría con plazo, cuando lo cambia, la lista muestra el nuevo.
26. Dado un valor vacío, no entero, menor que 3 o mayor que 90, cuando intenta fijarlo, entonces no se envía nada y ve "Escribe un número de días entre 3 y 90."
27. Dado una categoría con plazo, cuando el `ADMIN` pulsa "Quitar" y lo confirma, entonces se envía `DELETE /api/v1/auto-close-deadlines/{categoryId}` y la categoría pasa a "Plazo general (7 días)".
28. Dado una respuesta 422 `INVALID_CATEGORY` o 404 `AUTO_CLOSE_DEADLINE_NOT_FOUND`, entonces ve su mensaje y la lista se vuelve a cargar; dado un 403 `FORBIDDEN` al cargar, fijar o quitar, ve "No tienes permiso.". En ningún caso la lista muestra un cambio que no se ha guardado.
29. Dado un `CITIZEN`, un `OPERATOR`, un `TECHNICIAN` o un `AUDITOR`, cuando abre `/admin/auto-close-deadlines`, entonces ve el aviso "Acceso denegado" con "Ir a mi área" (spec `frontend/019`), sin que se pida ningún plazo. Dado un `ADMIN` en `/admin`, entonces ve el acceso "Plazo de cierre".
30. Dado entradas de auditoría con `AUTO_CLOSE_DEADLINE_SET` y `AUTO_CLOSE_DEADLINE_REMOVED`, cuando el `ADMIN` abre la auditoría (`/audit-logs`; `/admin/audit-logs` solo redirige ahí), entonces ve "Plazo de cierre fijado" y "Plazo de cierre quitado".

Las fronteras de módulo las sigue verificando `ModularityTests`, y el contrato, `OpenApiContractTest`.

## Contrato (ADR-0008)

| Método | Ruta | Rol | Petición | Respuesta | Errores |
|---|---|---|---|---|---|
| GET | `/api/v1/auto-close-deadlines` | `ADMIN` | — | 200 `AutoCloseDeadlinesResponse` | 401, 403 `FORBIDDEN` |
| PUT | `/api/v1/auto-close-deadlines/{categoryId}` | `ADMIN` | `SetAutoCloseDeadlineRequest` | 201 `AutoCloseDeadlineResponse` con `Location` si lo crea; 200 `AutoCloseDeadlineResponse` si lo sustituye o ya era el mismo | 400 `MALFORMED_REQUEST`, 401, 403 `FORBIDDEN`, 422 `INVALID_CATEGORY` o `VALIDATION_ERROR` |
| DELETE | `/api/v1/auto-close-deadlines/{categoryId}` | `ADMIN` | — | 204 | 400 `MALFORMED_REQUEST`, 401, 403 `FORBIDDEN`, 404 `AUTO_CLOSE_DEADLINE_NOT_FOUND` |

Orden de los errores: 400 o 422 `VALIDATION_ERROR` → 401 → 403 → 422 `INVALID_CATEGORY` (al fijar) o 404 (al quitar), como la 012.

```java
// lifecycle.web
public record SetAutoCloseDeadlineRequest(@NotNull @Min(3) @Max(90) Integer days) {}

// lifecycle (paquete raíz)
public record AutoCloseDeadlineResponse(Long categoryId, int days, Long updatedBy, Instant updatedAt) {}

/** defaultDays: el plazo general (urbanpulse.lifecycle.auto-close-days), para las categorías sin plazo propio. */
public record AutoCloseDeadlinesResponse(int defaultDays, List<AutoCloseDeadlineResponse> deadlines) {}
```

`days` lleva la unidad en el nombre, como pide ADR-0008. Error nuevo, con su excepción que extiende `shared.DomainException`:

| Código | HTTP | Mensaje |
|---|---|---|
| `AUTO_CLOSE_DEADLINE_NOT_FOUND` | 404 | "La categoría no tiene plazo de cierre propio" |

En la fase de build se regenera `docs/api/openapi.json` (`./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`) y, con él, los tipos generados del frontend. El resto del contrato no cambia: el aviso es un `NotificationResponse` más.

## Eventos (ADR-0004)

- Publica: `shared.AuditableAction` (`AUTO_CLOSE_DEADLINE_SET` y `AUTO_CLOSE_DEADLINE_REMOVED`, decisión 7), dentro de la transacción. El cierre sigue publicando `IncidentStatusChanged` con actor nulo (spec 006). El aviso previo, si el dueño tiene el correo activo, publica `NotificationCreated` (spec 005), igual que el resto de avisos. Ningún evento de dominio nuevo.
- Consume: ninguno nuevo.

## Datos (ADR-0005)

Una migración nueva de `lifecycle` en `src/main/resources/db/migration/`, `V<yyyyMMddHHmm>__lifecycle_create_auto_close_deadlines.sql`; el instante se fija en el build, posterior a la última migración de `develop`. Tabla `auto_close_deadlines`:

| Columna | Tipo | Restricciones |
|---|---|---|
| `category_id` | `bigint` | PK, sin FK (la categoría es de `identity`, ADR-0003) |
| `days` | `integer` | no nula; `CHECK (days between 3 and 90)` |
| `updated_by` | `bigint` | no nula, sin FK |
| `updated_at` | `timestamp(6) with time zone` | no nula |

Quitar el plazo borra la fila. Sin más índices que la clave primaria (decisión 12). El aviso usa la tabla `notifications` sin cambios. Propiedad nueva en `application.yml`: `urbanpulse.lifecycle.auto-close-warning-days: ${URBANPULSE_AUTO_CLOSE_WARNING_DAYS:2}`, documentada en `docs/deployment.md`.

## Impacto en otros módulos

- **P1 (`identity`), Nacho:** solo se usa lo que ya es público: `CatalogService.categoryExists`, `CurrentUserService.requireAnyRole` y `currentUserId`, y la auditoría con `AuditableAction`. No se toca `/categories` ni `Category`. Se le declaran dos cambios en su frontend, como en la 012, con sus tests:
  - `frontend/src/features/identity/admin/adminMessages.ts`: `AUTO_CLOSE_DEADLINE_SET` ("Plazo de cierre fijado") y `AUTO_CLOSE_DEADLINE_REMOVED` ("Plazo de cierre quitado") en `auditActions` (test en `AuditLogPage.test.tsx`).
  - `frontend/src/features/identity/admin/AdminHomePage.tsx`: el acceso "Plazo de cierre" (test en `AdminHomePage.test.tsx`).
  - Se reutilizan sin cambiarlos `listCatalog`, `Category`, `LoadState` y `admin.css` (decisión 14).
  - El rol `AUDITOR` (spec `identity/013`, #320) ya está en `develop`: no hace falta nada en P1; los criterios 7 y 29 lo prueban.
- **P2 (`incidents`):** ninguno. Se usa `IncidentService.findById` (categoría, título y dueño) e `InvalidCategoryException`, públicos.
- **P4 (`search`), P5 (`urbancontext`):** ninguno. Los eventos no cambian.
- **lifecycle, specs 003, 005 y 006:** la tarea gana el cálculo del plazo y el aviso; la inserción idempotente y el correo no cambian. La spec `lifecycle/016` (confirmación del ciudadano, #329, ya integrada) añade otro camino de `RESOLVED` a `CLOSED`: una incidencia confirmada ya no es candidata, porque su último cambio deja de ser `RESOLVED`. Por eso el aviso dice "confírmala o reábrela" (decisión 8).
- **Frontend de `lifecycle`:** `frontend/src/features/lifecycle/admin/` (página, cliente y tests). La ruta `/admin/auto-close-deadlines` (solo `ADMIN`, dueño P3) en `frontend/src/app/access.ts`, `frontend/src/app/routes.tsx` y la tabla "Rutas" de la spec `frontend/001`.
- **Documentación, en la fase de build:** cerrar la D-L16 en `docs/specs/lifecycle/deuda-tecnica.md` y anotarlo en la spec 006, la fila de la 017 en `docs/specs/lifecycle/README.md`, la propiedad nueva en `docs/deployment.md` y `CHANGELOG.md`.

## Supuestos

1. `[CONFIRMADO]` La categoría de una incidencia es opcional y no cambia después de crearla (supuesto 1 de la spec 012).
2. `[CONFIRMADO]` `CatalogService.categoryExists` da `false` para una categoría inactiva, inexistente o `null` (spec `identity/006`).
3. `[CONFIRMADO]` Los avisos son texto libre guardado al crearse, con clave única `(event_key, recipient_id)` e `insertIfAbsent`, y el correo envía ese mismo texto (specs 003, 005 y 008): el aviso previo no necesita tabla ni pantalla nuevas.
4. `[CONFIRMADO]` La tarea corre una vez al día (03:00 por defecto) y su selección y cierre ya son idempotentes (spec 006).
5. `[CONFIRMADO]` Rango de 3 a 90 días (decisión 2) y aviso 2 días antes (decisión 8).
6. `[CONFIRMADO]` Umbrales de la medición: consulta de candidatas por debajo de 2 s y tarea por debajo de 5 minutos con 1.000.000. Los valores se fijaron antes de medir; aplicar los 5 minutos solo al día a día se decidió después de la primera medición (decisión 12). El DD-007 no tiene SLO para tareas en segundo plano ni para consultas (decisión 12).
7. `[CONFIRMADO]` Aplicar el plazo vigente al comprobar, con las consecuencias de la decisión 10.

## Deuda técnica

- **Se cierra D-L16** (en la fase de build): plazo por categoría y aviso previo.
- **Se abre [D-L23](../deuda-tecnica.md):** sin umbral para la ejecución que sigue a acortar el plazo de una categoría grande (decisión 12).

## Preguntas abiertas

Ninguna. El rango y el aviso están en las decisiones 2 y 8, el plazo vigente al comprobar en la decisión 10, los umbrales de la medición y su origen en la decisión 12, y el envoltorio del listado en la decisión 13.
