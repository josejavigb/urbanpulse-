# Guía visual del MVP

Maquetas de José para la primera versión: móvil primero, una sola paleta y un solo componente de cada cosa. El cliente web (spec `frontend/001`) ya trae la paleta y los componentes base; cada bloque monta sus pantallas con ellos.

| Imagen | Pantalla | Ruta | Dueño |
|---|---|---|---|
| [01-guia-de-estilo.png](01-guia-de-estilo.png) | Colores, estados, prioridad, tipografía, componentes y reglas | — | — |
| [02-entrar.png](02-entrar.png) | Entrar | `/login` | P1 |
| [03-crear-cuenta.png](03-crear-cuenta.png) | Crear cuenta | `/register` | P1 |
| [04-mis-incidencias.png](04-mis-incidencias.png) | Mis incidencias | `/incidents` | P2 |
| [05-nueva-incidencia.png](05-nueva-incidencia.png) | Nueva incidencia | `/incidents/new` | P2 |
| [06-detalle-ciudadano.png](06-detalle-ciudadano.png) | Detalle, visto por el ciudadano | `/incidents/:id` | P5 |
| [07-detalle-operador.png](07-detalle-operador.png) | Detalle, visto por el operador, con el panel de acciones | `/incidents/:id` | P5, y P3 el panel |
| [08-bandeja.png](08-bandeja.png) | Bandeja del personal | `/inbox` | P4 |
| [09-mapa.png](09-mapa.png) | Mapa de incidencias | `/map` | P4 |
| [10-avisos.png](10-avisos.png) | Avisos | `/notifications` | P3 |
| [11-detalle-ciudadano-resuelta.png](11-detalle-ciudadano-resuelta.png) | Detalle, visto por el ciudadano, con la incidencia resuelta: "¿Sigue igual?" y reabrir | `/incidents/:id` | P5, que monta `ReopenAction` de P3 |
| [12-detalle-operador-resuelta.png](12-detalle-operador-resuelta.png) | Detalle, visto por el operador, con la incidencia resuelta: cerrar o reabrir | `/incidents/:id` | P5, y P3 el panel |

## Cómo se usa en el código

La spec `frontend/007` adapta la estructura compartida: la navegación inferior móvil pasa a lateral desde 1024px, y la cabecera mantiene marca, título y rol. Se conserva esta paleta y los componentes de la guía. El personal tiene acceso a Nueva; Mapa se identifica como En preparación hasta la entrega de RF08. El cambio de distribución no duplica ni remonta las pantallas.

- **Colores, radios, alto mínimo y fuente:** las variables `--up-*` de `frontend/src/ui/tokens.css`. No escribas un color a mano.
- **Componentes:** `frontend/src/ui/` (`Button`, `TextField`, `SelectField`, `Alert`, `Card`, `AppHeader`, `StatusBadge`, `PriorityBadge`). Una pantalla con sesión va dentro de `Page` (`frontend/src/app/Page.tsx`), que pone la cabecera.
- **Textos de error:** `messageFor(code)` de `frontend/src/lib/errors.ts`, con los textos de tus propios `code`.
- **Quién hizo un cambio:** `changeActorLabel(actor)` de `features/incidents/detail` ("Tú", "El personal", "El sistema", "Persona que reportó" o el nombre, si el servidor lo envía).
- **Quién escribió un comentario:** `actorLabel(actorId, currentUserId)` de `frontend/src/lib/actor.ts` ("Tú" o "Personal").
- **Fechas:** `relativeTime(instant)` de `frontend/src/lib/format.ts` ("hace 2 h", "ayer"), en hora de Madrid.

### Reglas que seguimos todos

Copiadas de la guía:

- Se diseña para **360 px** y luego se adapta al ordenador.
- Todo lo que se toca mide **48 px** de alto como mínimo.
- Las esquinas son de 12 px en tarjetas y 10 px en botones y campos.
- Los errores salen según el `code` del ProblemDetail, nunca según el texto del mensaje.
- Un error o un resultado se anuncia en una región `aria-live`.
- Estados y prioridades siempre con texto, no solo con color.
- Iconos en trazo de 2 px. Sin emojis.

### Variables CSS

Las mismas de la imagen de la guía, para copiarlas:

```css
:root {
  --up-primary: #0F5C8C;  --up-primary-dark: #0A3F61;
  --up-primary-tint: #E6F1F8;
  --up-ink: #14202B;  --up-muted: #5B6B78;
  --up-bg: #F3F6F9;  --up-surface: #FFFFFF;
  --up-border: #D7DEE5;  --up-danger: #B42318;
  --up-radius: 12px;  --up-radius-sm: 10px;
  --up-tap: 48px;
  --up-font: 'Inter', system-ui, sans-serif;
}
```

Los colores de cada estado y prioridad no vienen como variables en la guía: `tokens.css` los toma de la imagen.

## Lo que no encaja con el backend

José corrigió las maquetas tras la primera revisión. Ya no muestran:
- la dirección: no hay geocodificador en la v1;
- los filtros ni el botón "Reabrir" de mis incidencias (reabrir vive en el detalle: ver la nota de abajo);
- el botón flotante "Nueva incidencia";
- el recuento "sin leer";
- el rol de quien hizo un cambio: ahora "Tú" o "Personal".

**Reabrir** vive en el detalle de la incidencia, no en *mis incidencias*: lo construye P3 (`ReopenAction` para el ciudadano en `RESOLVED`, y la acción "Reabrir" del panel para el operador; spec `frontend/002`). El motivo es obligatorio, y el ciudadano solo puede reabrir las suyas.

Quedan estas cosas que el código tiene que tener en cuenta. Revisa la fila de tu pantalla antes de empezar.

| Maqueta | Qué pasa | Qué hacer |
|---|---|---|
| **Prioridad**, posición, categoría y filtros por estado o **"Urgentes"** en la bandeja y el mapa | El listado actual (`IncidentSummary`) no trae ni prioridad ni posición, y solo filtra por `reporter=me`. La bandeja del personal (RF07) y el mapa (RF08) todavía no tienen endpoint. | El endpoint de la bandeja de P4 debería devolver prioridad, categoría y posición, y filtrar por estado y prioridad. |
| **Quién** hizo un cambio o un comentario | El historial trae `actor`, con lo que puede ver cada rol (spec `lifecycle/023`). Los comentarios solo traen el id de su autor. | `changeActorLabel(actor)` en los historiales y `actorLabel(actorId, user.id)` en los comentarios. El alta de la incidencia ("Incidencia reportada") sale de su `createdAt` y su `reporterId`, no del historial. |
| **Fotos** en el detalle | `GET /attachments/{id}/content` pide el token, y un `<img src>` no lo manda. | `fetchBlob` de `frontend/src/api/client.ts` y `URL.createObjectURL`, con `revokeObjectURL` al desmontar. |
| **"Contexto urbano"** en el detalle del operador | Puede tardar en calcularse (ADR-0004), y solo lo ve el `OPERATOR`. | Mostrar "Calculando…", no un error. Al ciudadano no se le muestra. |
| **Categoría** en tarjetas y detalle ("Alumbrado") | Las incidencias solo traen `categoryId`. | Pedir una vez `GET /api/v1/categories` (sin token) y mostrar el nombre. |
