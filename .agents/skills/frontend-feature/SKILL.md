---
name: frontend-feature
description: "Convenciones del cliente móvil de UrbanPulse (React Native + TypeScript): cliente de API con tipos generados, geolocalización, cámara o galería y tests con Jest + React Native Testing Library. Úsala al crear o modificar código en frontend/."
---

# Cliente móvil: pantallas y funcionalidades

Decisión: ADR-0009 (`accepted`): React Native + TypeScript. Tests: ADR-0011. Contrato de la API: ADR-0008. Lo que ningún ADR define va marcado **[PENDIENTE]**: no lo improvises; pregunta o abre una spec.

**Fuera de la v1: mapas (RF08).** ADR-0009 contempla `react-native-maps`, pero el equipo los aplazó: no añadas mapas ni su dependencia.

Si `frontend/` aún no existe, crearlo es una spec en sí misma: no lo improvises dentro de otra tarea.

## Estructura

**[PENDIENTE]** Estructura de carpetas, navegación, Expo o React Native CLI, y gestión de estado. ADR-0009 solo fija React Native + TypeScript.

## Reglas

1. **Tipos de la API generados** con `openapi-typescript` a partir de `docs/api/openapi.json` (ADR-0008). No declares a mano tipos que ya están en el contrato. Ruta de salida de los tipos: **[PENDIENTE]**.
2. **Errores:** el cliente convierte un ProblemDetail en un error tipado. La interfaz decide qué mostrar según `code`, **nunca** según el texto de `message` (ADR-0008).
3. **HTTPS:** la aplicación consume la API REST por HTTPS (ADR-0009).
4. **Geolocalización:** la del dispositivo (ADR-0009). Envía `accuracyMeters` (RF04) y contempla el permiso denegado. Cómo corrige la persona la posición sin mapa ni geocodificador: **[PENDIENTE]**.
5. **Adjuntos:** cámara o galería (ADR-0009). Valida tipo y tamaño en el cliente (RF05); el servidor vuelve a validar. Los tipos permitidos están en ADR-0010 (en propuesta).
6. **Lógica geoespacial en el backend** (ADR-0009): el cliente no calcula proximidad ni asocia activos.
7. **Consistencia eventual** (ADR-0004, en propuesta): tras crear una incidencia, su contexto y sus duplicados pueden tardar. Muestra un estado "calculando…", no un error.
8. **Estado:** local con React. No metas una librería de estado global sin un ADR.
9. **Accesibilidad:** criterios para React Native **[PENDIENTE]**.

## Tests (ADR-0011)

- Jest + React Native Testing Library. Prioriza la lógica y los componentes críticos.
- Mocks para la API, la geolocalización, la cámara y otras APIs del dispositivo.
- Simular la API con MSW: **[PENDIENTE]**. ADR-0008 lo cita como mock del frontend; su encaje con React Native y Jest no está decidido.
- Los E2E no son obligatorios; su herramienta se decidiría con un ADR nuevo.
- Antes de cerrar: `npm test`. Lint y build: **[PENDIENTE]**.
