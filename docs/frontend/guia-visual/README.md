# Guía visual del MVP

Maquetas de José para la primera versión: móvil primero, una sola paleta y un solo componente de cada cosa. El cliente web (spec `frontend/001`) ya trae la paleta y los componentes base; cada bloque monta sus pantallas con ellos.

| Imagen | Pantalla | Ruta | Dueño |
|---|---|---|---|
| [01-guia-de-estilo.webp](01-guia-de-estilo.webp) | Colores, estados, prioridad, tipografía, componentes y reglas | — | — |
| [02-entrar.png](02-entrar.png) | Entrar | `/login` | P1 |
| [03-crear-cuenta.png](03-crear-cuenta.png) | Crear cuenta | `/register` | P1 |
| [04-mis-incidencias.png](04-mis-incidencias.png) | Mis incidencias | `/incidents` | P2 |
| [05-nueva-incidencia.png](05-nueva-incidencia.png) | Nueva incidencia | `/incidents/new` | P2 |
| [06-detalle-ciudadano.webp](06-detalle-ciudadano.webp) | Detalle, visto por el ciudadano | `/incidents/:id` | P5 |
| [07-detalle-operador.webp](07-detalle-operador.webp) | Detalle, visto por el operador, con el panel de acciones | `/incidents/:id` | P5, y P3 el panel |
| [08-bandeja.png](08-bandeja.png) | Bandeja del personal | `/inbox` | P4 |
| [09-mapa.png](09-mapa.png) | Mapa de incidencias | `/map` | P4 |
| [10-avisos.png](10-avisos.png) | Avisos | `/notifications` | P3 |

## Cómo se usa en el código

- **Colores, radios, alto mínimo y fuente:** las variables `--up-*` de `frontend/src/ui/tokens.css`. No escribas un color a mano.
- **Componentes:** `frontend/src/ui/` (`Button`, `TextField`, `Alert`, `Card`, `AppHeader`, `StatusBadge`, `PriorityBadge`). Una pantalla con sesión va dentro de `Page` (`frontend/src/app/Page.tsx`), que pone la cabecera.
- **Textos de error:** `messageFor(code)` de `frontend/src/lib/errors.ts`, con los textos de tus propios `code`.
- **Quién hizo un cambio o un comentario:** `actorLabel(actorId, currentUserId)` de `frontend/src/lib/actor.ts` ("Tú", "Personal" o "Sistema").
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

En la imagen de la guía el bloque sale cortado. Este es el completo, que José pasó aparte:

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

Las maquetas muestran algunas cosas que hoy no da la API, que ninguna spec ni issue prevé o que chocan con algo ya decidido. Revisa la fila de tu pantalla antes de empezar.

| Maqueta | Qué pasa | Qué hacer |
|---|---|---|
| La **dirección** en tarjetas, detalle, bandeja y mapa ("Calle Marqués de Larios, 12") | No habrá dirección en la v1: el geocodificador está fuera (AGENTS.md) y `normalizedAddress` llega vacío. El listado (`IncidentSummary`) tampoco trae posición. | En las tarjetas, la categoría y la fecha. En el detalle, el mapa con el punto. El operador puede ver el barrio y el distrito del contexto urbano; el ciudadano, no (ese endpoint es solo para `OPERATOR`). |
| Filtros **Todas / Abiertas / Cerradas** en mis incidencias | `GET /incidents?reporter=me` no filtra por estado. | Pedirlo a P2, filtrar en el cliente lo ya cargado o quitarlos en la v1. |
| Botón **Reabrir** en la tarjeta de mis incidencias | `:reopen` exige un motivo (spec `lifecycle/001`). | El botón abre el campo del motivo, o la acción va solo en el detalle. |
| **Quién** hizo un cambio o un comentario ("Operador · hace 1 h") | El historial y los comentarios solo traen el id del actor, sin nombre ni rol, y no hay un endpoint para consultar otro usuario. Con el cierre automático por plazo (spec `lifecycle/006`), el actor del historial es nulo. | `actorLabel`: "Tú", "Personal" o "Sistema". Si se quiere el rol o el nombre, hay que pedirlo. |
| **Fotos** en el detalle | `GET /attachments/{id}/content` pide el token, y un `<img src>` no lo manda. | `fetchBlob` de `frontend/src/api/client.ts` y `URL.createObjectURL`, con `revokeObjectURL` al desmontar. |
| **Prioridad**, posición y filtro **"Urgentes"** en la bandeja y el mapa | El listado actual no trae prioridad ni posición. La bandeja del personal (RF07) y el mapa (RF08) todavía no tienen endpoint. | El endpoint de la bandeja de P4 debería incluir prioridad, categoría y posición. |
| **"2 sin leer"** en avisos | `GET /notifications` no da un recuento de no leídos. | Contar sobre lo ya cargado, o pedirlo a P3. |
| Botón flotante **"Nueva incidencia"** y pestaña **"Nueva"** | Hacen lo mismo. | La barra inferior ya trae la pestaña. El botón flotante lo decide P2. |
| **"Contexto urbano"** en el detalle | Puede tardar en calcularse (ADR-0004). | Mostrar "Calculando…", no un error, como dice la propia maqueta. |
