---
status: accepted
date: 2026-10-03
---

# Documentar la arquitectura como código: C4 en Structurizr y ADR en Markdown

## Contexto

- El enunciado exige que cada cambio relevante actualice el modelo C4, un ADR y las pruebas.
- Somos 5 personas y trabajamos con 3 asistentes de IA (Claude, ChatGPT/Codex, Gemini). Un diagrama dibujado a mano en draw.io se desincroniza enseguida del código y entre niveles: el nivel 1 y el nivel 2 del C4 inicial ya no coincidían en los actores.
- Los apuntes de la asignatura proponen guardar `workspace.dsl` y los ADR en `docs/` dentro del repositorio.

## Opciones consideradas

1. Un fichero draw.io por diagrama y los ADR en un documento compartido (Drive/Word).
2. Structurizr DSL (un modelo, varias vistas) y los ADR en Markdown dentro del repositorio.
3. PlantUML C4 o Mermaid, con un fichero por diagrama.

## Decisión

Opción 2.

- `docs/architecture/workspace.dsl` es la **única fuente** del modelo C4. Los diagramas se generan; no se dibujan.
- Los ADR viven en `docs/architecture/adrs/`, en formato MADR: cabecera YAML con `status` y `date`, y título `# ...`. Structurizr los importa con `!adrs adrs madr` y los muestra en la pestaña *Decisions*.
- Nombre de fichero: `NNNN-verbo-en-infinitivo-o-tema.md` (4 dígitos, minúsculas, guiones).
- Estados: `proposed`, después `accepted` (tras revisión en un PR aprobado por al menos 2 personas), y por último `deprecated` o `superseded`.
- **Un ADR aceptado no se reescribe.** Si la decisión cambia, se crea uno nuevo que lo sustituye, y en el antiguo solo se actualiza `status` (por ejemplo, `superseded by 0012`).
- El draw.io inicial (`urbanpulse-c4-inicial.drawio`) queda como histórico y no se mantiene.
- La carpeta `docs/adrs/` se integra aquí. ADR-0001 conserva su número y su contenido, y solo gana la cabecera YAML. Tiene que estar dentro de `docs/architecture/`, porque es la carpeta que se monta en el contenedor de Structurizr.

## Consecuencias

- (+) Los diagramas son coherentes entre niveles: las relaciones del contexto se deducen de las de contenedores.
- (+) Los cambios de arquitectura se revisan en el PR como cualquier código, y las IAs pueden leer y modificar el modelo porque es texto.
- (−) Hay que aprender la DSL, y para ver los diagramas hace falta Docker (`structurizr/structurizr local`) o el playground web.
- (−) La colocación manual de cajas se guarda en `workspace.json`, que también hay que versionar.
