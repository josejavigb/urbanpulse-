### Fixed

- La web sube cada foto o vídeo con `Idempotency-Key` en el detalle, la ficha del técnico y el alta (spec `frontend/024`, issue #457). Si se pierde la respuesta, reintentar el mismo archivo ya no lo guarda dos veces, y un 202 se muestra como pendiente, con "Comprobar", en lugar de "Archivo añadido".
