# Deuda técnica y decisiones a revisar · cliente web (`frontend`)

Decisiones tomadas a conciencia para avanzar en la v1 que pueden dar problemas más adelante. Cada spec del frontend que añada o resuelva una entrada actualiza esta tabla en su mismo PR. Mismo formato que `docs/specs/lifecycle/deuda-tecnica.md`.

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen (spec) | Estado |
|---|---|---|---|---|---|---|---|
| D-F1 | "Resolver" se muestra a todo técnico en `IN_PROGRESS`; si la empezó otro, el 403 `FORBIDDEN` se traduce a "Solo el técnico que la empezó puede resolverla." | `IncidentResponse` no dice quién la empezó, y consultar `GET /api/v1/incidents/{id}/assignments` en cada detalle es una petición más | Un técnico ve un botón que no puede usar y solo lo sabe al pulsarlo | Los técnicos se quejen del botón, o el detalle ya pida las asignaciones por otra razón | Consultar el técnico de la asignación activa, o que `IncidentResponse` lo traiga | #129 (spec frontend/002) | Abierta |
| D-F2 | Sin contador de no leídos en la campana y sin avisos en tiempo real: la pantalla de avisos se actualiza al abrirla | La API no da el recuento ni avisa en tiempo real, y añadirlo es trabajo del backend fuera del alcance del #130 | Quien no abre "Avisos" no sabe que tiene algo nuevo (el correo lo cubre si lo activa) | Los usuarios echen de menos saber si tienen avisos sin entrar | Un recuento de no leídos en la API y, si hace falta, una consulta periódica | #130 (spec frontend/003) | Abierta |
