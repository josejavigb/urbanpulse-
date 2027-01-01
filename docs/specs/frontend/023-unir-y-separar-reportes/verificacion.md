# Verificación · 023 · Entrega 1

2026-12-28, con el backend de esta rama, la web servida por Vite y Chrome dirigido por un script. Entorno desechable: proyecto de Compose propio, PostgreSQL en memoria y sin volúmenes. Las uniones se prepararon con el SQL del [plan](plan.md), paso 7, porque `:merge` todavía no tiene endpoint.

La web se abrió por HTTP con la dirección de red del ordenador (`http://<ip-del-ordenador>:5173`), no por `localhost`.

## Comprobado

| Criterio | Qué se comprobó |
|---|---|
| 1 | El operador, el técnico y el administrador ven «2 reportes» y los dos reportes, primero el más reciente |
| 3 | Ana abre `/incidents/{id de su reporte}` y Luis el del suyo, también después de separar. No ven ni el número ni la tarjeta |
| 6 | Los comentarios de los dos salen como «Persona que reportó» |
| 7 | El formulario recibe el foco y queda a la vista |
| 9 | Se lee «Reporte … separado.», con el enlace, y sigue a la vista con un solo reporte. La incidencia nueva está reportada, sin asignar y con la foto y el comentario de su reporte; la original conserva los del otro |
| 10 | Sin conexión, y con un 409 real (otra persona rechaza la incidencia con el formulario abierto): se explica y el motivo sigue escrito, también después de «Actualizar incidencia» |
| 11 | El reintento tras el corte lleva la misma `Idempotency-Key` |
| 12 | El técnico, el administrador y el operador con la incidencia rechazada no tienen «Separar reporte» |
| 15 | 320, 360, 390, 768 y 1366 px, en claro y en oscuro, con títulos de 200 caracteres sin espacios: sin desplazamiento horizontal y todo lo que se toca en la tarjeta a 48 px o más. Separar entero solo con el teclado |
| 16 | En esa dirección `crypto.randomUUID` no existe, y separar funciona |

## Capturas a 360 px

| Reportes | Separar | Conflicto | Resultado | Título largo, oscuro |
|---|---|---|---|---|
| ![Lista con dos reportes](screenshots/reportes-360.png) | ![Formulario del motivo](screenshots/separar-360.png) | ![Aviso del 409 con el motivo escrito](screenshots/conflicto-360.png) | ![Resultado con el enlace](screenshots/resultado-360.png) | ![Títulos de 200 caracteres](screenshots/titulo-largo-oscuro-360.png) |

## Sin probar

- **En un móvil de verdad.** El ancho, el tacto y la página por HTTP se simularon en Chrome de escritorio. Falta abrirla desde un teléfono de la misma red con `npm run dev -- --host`.
- **Con un lector de pantalla.** Los tests comprueban las regiones `aria-live` y las etiquetas, no lo que se oye.
- **El aviso «Escribe el motivo.» no va en una región `aria-live`**: el campo común (`TextField`) lo enlaza con `aria-describedby`, como en el resto de formularios. Los errores del servidor y el resultado sí se anuncian.
- **El historial y los avisos de los ciudadanos tras separar**, que dependen de la deuda D-35 de `incidents` (José).

## Encontrado

Si se separa el reporte con el que nació la incidencia, al recargar los comentarios del ciudadano que queda salen como «Personal». Con un solo reporte no se pide la lista, y la API sigue devolviendo como `reporterId` a quien la creó. Era la deuda [D-F7](../deuda-tecnica.md), resuelta el 2026-12-29: cada comentario dice si lo escribió un reportante (`fromReporter`).
