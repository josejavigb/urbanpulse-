# Deuda técnica y decisiones a revisar · `shared` (P1)

Decisiones tomadas a conciencia que pueden dar problemas más adelante. Cada spec de `shared` que añada o resuelva una entrada actualiza esta tabla en su mismo PR. Mismo formato que las de los demás módulos (`AGENTS.md`, "Deuda técnica").

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen (spec) | Estado |
|---|---|---|---|---|---|---|---|
| D-SH1 | El reenvío manual desde `/api/v1/failed-events` usa `deliver`: en un evento que se entregó con `deliverAndRead`, vuelve a entregar pero no lee ni guarda la respuesta | La respuesta la guarda el listener de cada módulo, que el reenvío manual no ejecuta; y el servicio es idempotente, así que repetir no duplica nada | Una incidencia cuyo contexto falló y se reenvía a mano sigue sin contexto en el monolito (degradación controlada, RF26) | P5 confirme cómo quiere recuperar el contexto de esas incidencias (pregunta abierta de la spec `shared/006`) | Que el reenvío manual vuelva a publicar el evento para que lo procese su listener, o un reenvío propio de `urbancontext` | `shared/006` | Abierta |
