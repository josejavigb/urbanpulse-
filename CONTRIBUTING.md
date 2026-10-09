# Cómo contribuir a UrbanPulse

Proyecto de la asignatura en la UMA, desarrollado por 5 personas. Las reglas completas de trabajo (también para asistentes de IA) están en [`AGENTS.md`](AGENTS.md); este fichero es el resumen para quien llega al repositorio.

## Preparar el entorno

1. Requisitos: Java 17, Maven y Docker.
2. Copia `.env.example` a `.env` si necesitas cambiar algún valor (los valores por defecto sirven en local).
3. Base de datos: `docker compose up -d`
4. Tests: `mvn -B verify`
5. Arrancar: `mvn spring-boot:run` (Swagger en http://localhost:8080/swagger-ui.html)

Más detalle en [`docs/deployment.md`](docs/deployment.md).

## Forma de trabajar: spec → plan → build → test

Para toda funcionalidad que toque más de un fichero o un contrato:

1. **Spec** en `docs/specs/<modulo>/<NNN-slug>/spec.md`. Espera aprobación.
2. **Plan** en `plan.md` de la misma carpeta. Espera aprobación.
3. **Build**: un paso del plan cada vez, con el cambio mínimo.
4. **Test**: escribe y ejecuta los tests de cada paso; la suite completa debe estar en verde.

Un bug se arregla primero con un test que lo reproduzca (`@Tag("regression")`) y después con el arreglo.
Procedimiento y plantillas: `.agents/skills/feature-workflow/`.

## Ramas, commits y Pull Requests

- Ramas cortas: `feat/<modulo>-<slug>`, `fix/<modulo>-<slug>`.
- Commits con [Conventional Commits](https://www.conventionalcommits.org/es/): `feat(incidents): crear incidencia`.
- Nunca se hace push directo a `main`. El PR es pequeño, enlaza la spec y necesita **CI en verde y 1 revisión**.
- Actualiza `CHANGELOG.md` en `[Unreleased]` si el cambio es visible para quien usa la API.

## Convenciones

- Código en inglés; comentarios, documentación, specs y ADR en español.
- DTO siempre `record`, con Bean Validation. Nunca se exponen entidades.
- API REST según ADR-0008. Cada bloque es dueño de sus entidades: otro bloque las usa solo a través del `Service` del dueño.
- Los secretos van en variables de entorno, nunca en el repositorio ni en los logs.
- Nunca se borra, desactiva ni debilita un test para que pase.

## Decisiones de arquitectura

Las decisiones estructurales se proponen como ADR en `docs/architecture/adrs/`. No se añaden tecnologías nuevas sin un ADR aprobado.
