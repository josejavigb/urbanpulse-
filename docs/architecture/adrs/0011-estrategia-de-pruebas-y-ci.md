---
status: accepted
date: 2026-10-09
---

# ADR-0011: Estrategia de pruebas e integración continua

## Contexto

UrbanPulse será desarrollado por varios miembros del equipo en paralelo.

El sistema incluye:
- un backend basado en Spring Boot;
- una base de datos PostgreSQL;
- un cliente móvil desarrollado con React Native;
- integración con servicios y fuentes externas.

El trabajo colaborativo y la incorporación progresiva de nuevas funcionalidades hacen necesario disponer de una estrategia mínima de pruebas e integración continua que permita detectar errores antes de integrar cambios en las ramas principales.

La estrategia debe ser suficientemente sencilla para una primera versión del proyecto y poder ampliarse posteriormente si aparecen nuevas necesidades.

## Opciones consideradas

### 1. Realizar únicamente pruebas manuales

Ventajas:
- menor esfuerzo inicial;
- no requiere configuración adicional.

Inconvenientes:
- mayor riesgo de introducir regresiones;
- difícil repetibilidad;
- peor adaptación al trabajo de varios desarrolladores;
- mayor probabilidad de detectar errores tarde.

### 2. Automatizar todas las capas desde el inicio

Incluiría pruebas unitarias, integración, E2E, cobertura obligatoria, análisis estático y pruebas completas de frontend y backend.

Ventajas:
- alta capacidad de detección de errores;
- mayor confianza en los cambios.

Inconvenientes:
- elevada complejidad inicial;
- mayor tiempo de configuración y mantenimiento;
- puede desviar esfuerzo del desarrollo funcional durante las primeras iteraciones.

### 3. Estrategia incremental de pruebas automatizadas

Comenzar con pruebas unitarias y de integración básicas en backend y frontend, ejecutadas automáticamente mediante integración continua.

Las pruebas más complejas se incorporarán cuando el sistema lo requiera.

## Decisión

Se adopta una estrategia incremental de pruebas automatizadas.

Cada módulo deberá incluir pruebas acordes a su responsabilidad y complejidad.

La integración continua se realizará mediante GitHub Actions.

## Backend

Para el backend Spring Boot se utilizarán inicialmente:

- JUnit para pruebas unitarias;
- Mockito para simular dependencias cuando sea necesario;
- AssertJ para facilitar las aserciones;
- MockMvc para probar controladores y endpoints REST.

Cuando una funcionalidad dependa de PostgreSQL o de comportamiento específico de la base de datos, se podrán utilizar pruebas de integración con Testcontainers.

No será obligatorio utilizar Testcontainers en todas las pruebas desde la primera versión.

## Cliente móvil

Para el cliente desarrollado con React Native se utilizarán inicialmente:

- Jest para pruebas unitarias;
- React Native Testing Library para pruebas de componentes;
- mocks para servicios externos, geolocalización, cámara u otras APIs del dispositivo cuando sea necesario.

Se priorizarán las pruebas de lógica y de componentes críticos.

## Pruebas E2E

Las pruebas end-to-end móviles no serán obligatorias en la primera versión.

Podrán incorporarse posteriormente si existen flujos suficientemente estables y críticos que justifiquen su coste de mantenimiento.

Ejemplos de flujos candidatos:

- inicio de sesión;
- registro de una incidencia;
- consulta del estado de una incidencia;
- validación y cambio de estado por parte del personal municipal.

La herramienta E2E concreta se decidirá mediante una nueva decisión arquitectónica si resulta necesario.

## Pruebas de integración

Se realizarán pruebas de integración especialmente en funcionalidades que involucren:

- persistencia en PostgreSQL;
- cambios del ciclo de vida de las incidencias;
- autenticación y autorización;
- integración con fuentes externas;
- almacenamiento de adjuntos.

Las integraciones con servicios externos deberán poder sustituirse por mocks o dobles de prueba para evitar que la indisponibilidad de una fuente externa bloquee la ejecución de la suite.

## Integración continua

GitHub Actions ejecutará automáticamente las comprobaciones principales en cada push o pull request.

### Backend

Inicialmente se ejecutará:

```bash
mvn test
```

En la práctica, el workflow `.github/workflows/ci.yml` ejecuta `./mvnw -B verify`, que incluye `mvn test` y además empaqueta el `.jar`. Los tests de integración con Testcontainers funcionan sin configuración adicional, porque los runners de GitHub traen Docker.

### Cuándo se ejecuta

- En cada pull request contra `develop` o `main`.
- En cada push a `develop` o `main`.
- A mano, desde la pestaña Actions (`workflow_dispatch`).

### Qué comprueba

- Que el backend compila y que todos los tests pasan.
- Que `.claude/` está sincronizado con `.agents/` (ver `.agents/README.md`).

Además, publica el informe de tests en el PR y guarda los informes como artefacto, también cuando algo falla.

### Integración en las ramas

El check `build` es obligatorio para integrar en `develop` y en `main`, junto con una revisión aprobada. Se configura en la protección de ramas de GitHub.

### Entrega continua

Cada push a `main` guarda el `.jar` como artefacto descargable durante 30 días. No hay despliegue automático: se añadirá con un ADR propio cuando se decida el entorno (por ejemplo, AWS).

### Cliente móvil

Cuando exista `frontend/`, se añadirá al workflow un job que ejecute sus tests con Jest.
