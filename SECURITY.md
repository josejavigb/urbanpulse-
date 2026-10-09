# Política de seguridad

## Versiones con soporte

UrbanPulse está en desarrollo (primera versión preliminar). Solo se da soporte a la rama `main`.

## Cómo reportar una vulnerabilidad

**No abras un issue público** para vulnerabilidades. Usa el apartado *Security → Report a vulnerability* (avisos privados de seguridad) de este repositorio en GitHub, o contacta directamente con las personas mantenedoras.

Incluye, si puedes: descripción, pasos para reproducirlo, impacto y versión o commit afectado. Intentaremos responder en un plazo razonable, teniendo en cuenta que es un proyecto académico.

## Buenas prácticas del proyecto

- Los secretos (contraseñas, claves, tokens) van en variables de entorno, nunca en el repositorio ni en los logs. Ver `.env.example`.
- Si se sube un secreto por error, se considera comprometido: hay que **rotarlo** y después purgarlo del historial.
- Los valores por defecto de `application.yml` y `docker-compose.yml` son solo para desarrollo local.
