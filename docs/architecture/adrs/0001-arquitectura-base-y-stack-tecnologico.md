---
status: accepted
date: 2026-10-02
---

>Nota: algunas decisiones de este ADR han sido sustituidas:
> - organización del código -> ADR-0003
> - gestión del esquema de base de datos -> ADR-0005
> - autenticación/autorización -> ADR-0007
<!-- Movido desde docs/adrs/001-arquitectura-base.md para que Structurizr lo importe (ADR-0002).
     Contenido original sin cambios; solo se añade la cabecera YAML. -->

# ADR-001: Arquitectura base y stack tecnológico de UrbanPulse

**Estado**: Aceptada (2 de octubre de 2026)

## Contexto

UrbanPulse es la plataforma cloud de gestión de incidencias urbanas del proyecto de la asignatura Desarrollo Software en Plataforma en la Nube (UMA). El enunciado del proyecto fija explícitamente el punto de partida: *"Partiremos de un monolito sencillo con tecnologías como Spring Boot y PostgreSQL..."* — no es una elección libre del equipo, es un requisito del enunciado.

Sobre esa base fija hay que decidir cómo se organiza el código, cómo se persiste localmente durante el desarrollo, y qué nivel de seguridad se implementa en esta primera fase, de forma que los 5 bloques del reparto (identidad, incidencia core, ciclo de vida, búsqueda/estadísticas, contexto urbano) puedan trabajar en paralelo sin pisarse.

## Opciones consideradas

1. **Organización del código por capas** (`controller/`, `service/`, `repository/`, `dto/`, `model/`...) vs. **por dominio/feature** (una carpeta por entidad, con sus propias capas dentro).
2. **Seguridad**: framework completo `spring-boot-starter-security` con JWT vs. una solución mínima manual (`spring-security-crypto` para hash de contraseñas + JWT hecho a mano con `jjwt`).
3. **Base de datos local**: PostgreSQL compartido en la nube desde el inicio vs. PostgreSQL local por desarrollador vía Docker.
4. **Gestión del esquema de BD**: migraciones versionadas (Flyway/Liquibase) desde el principio vs. `ddl-auto: update` de Hibernate mientras el modelo está en fase de diseño.

## Decisión

- **Monolito Spring Boot + PostgreSQL**, tal como fija el enunciado. Nada de microservicios salvo que un problema real lo justifique más adelante, y en ese caso se documentará en un nuevo ADR.
- **Organización por capas**, no por dominio. Es la estructura que se ve en clase y la que el equipo reconoce mejor para repartir el trabajo sin ambigüedad sobre dónde va cada cosa.
- **Seguridad mínima en esta fase**: `spring-security-crypto` (hash de contraseñas) + JWT manual con `jjwt`, sin el framework completo de Spring Security. Es suficiente para los RF actuales de identidad y roles, y evita la curva de configuración del framework completo mientras el equipo aún está montando la base.
- **PostgreSQL local vía `docker-compose.yml`**: cada desarrollador levanta su propia base de datos en local. No hay una instancia compartida en la nube en esta fase — simplifica el desarrollo individual y evita que un fallo de red bloquee a todo el equipo.
- **`ddl-auto: update`** mientras el modelo de datos está en construcción activa por los 5 bloques a la vez.

## Consecuencias

### Ventajas
- Arranque rápido: cualquiera clona el repo, levanta Docker y tiene la base de datos lista en minutos.
- La organización por capas es la que el equipo ya entiende, reduce fricción al repartir el trabajo por bloques funcionales en vez de por capa.
- La seguridad mínima cubre lo que piden los RF actuales sin sobre-ingeniería en una fase donde el foco es tener el dominio funcionando.

### Desventajas / concesiones aceptadas
- La seguridad manual con `jjwt` no escala bien si la gestión de permisos se complica (roles más finos, expiración/refresh de tokens, revocación). Migrar a `spring-boot-starter-security` es la vía prevista si eso ocurre — requerirá su propio ADR.
- `ddl-auto: update` no es seguro para producción ni rastrea el histórico de cambios del esquema; si el proyecto avanza más allá de esta fase de desarrollo, habrá que migrar a Flyway o Liquibase.
- Sin base de datos compartida, cada desarrollador puede tener datos de prueba distintos; para la demo conjunta habrá que acordar un dataset de ejemplo común.
