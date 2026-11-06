---
status: superseded by 0012
date: 2026-10-09
---

# ADR-0009: Cliente móvil con React Native

## Contexto

UrbanPulse está orientado principalmente al uso desde dispositivos móviles.

El ciudadano debe poder:
- registrar incidencias desde el lugar donde ocurren;
- obtener o seleccionar su ubicación;
- adjuntar fotografías u otras evidencias;
- consultar el estado de sus incidencias;
- visualizar incidencias en un mapa.

La aplicación cliente debe consumir la API REST expuesta por el backend Spring Boot.

## Opciones consideradas

1. SPA web responsive con React + TypeScript.
2. Aplicación PWA.
3. Aplicación móvil multiplataforma con React Native.
4. Aplicación nativa independiente para Android e iOS.

## Decisión

Se adopta React Native como tecnología para el cliente móvil.

Se utilizará TypeScript para el desarrollo del frontend.

La aplicación consumirá la API REST del backend UrbanPulse mediante HTTPS.

Para la representación de mapas se utilizará una biblioteca compatible con React Native, inicialmente react-native-maps.

La ubicación del usuario se obtendrá utilizando las capacidades de geolocalización del dispositivo.

La aplicación también podrá acceder a la cámara o galería para adjuntar evidencias a una incidencia.

La lógica de negocio geoespacial, como cálculos de proximidad, asociación con activos urbanos o análisis territorial, permanecerá en el backend.

## Consecuencias

### Positivas

- Una única base de código para Android e iOS.
- Acceso sencillo a geolocalización, cámara y galería.
- Mejor adaptación al uso móvil de UrbanPulse.
- Permite una experiencia similar a una aplicación nativa.
- Integración sencilla con la API REST del backend.

### Negativas

- Requiere herramientas específicas del ecosistema móvil.
- Algunas funcionalidades pueden depender de librerías nativas.
- Las pruebas en dispositivos y emuladores añaden complejidad.
- El despliegue es más complejo que el de una aplicación web tradicional.

## Verificación

La decisión se considerará correctamente aplicada cuando:

- la aplicación pueda ejecutarse en un dispositivo o emulador;
- pueda comunicarse con la API REST de UrbanPulse;
- pueda obtener la ubicación del dispositivo;
- pueda mostrar un mapa;
- pueda seleccionar una posición para una incidencia;
- pueda acceder a cámara o galería para adjuntar evidencias.
