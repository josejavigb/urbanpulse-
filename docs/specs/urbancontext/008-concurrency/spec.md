---
estado: implementada
modulo: urbancontext
rf: [RF22, RF26]
autor: juanjosolerg
fecha: 2026-10-27
---

# 008 · Concurrencia de contexto y selección de activos

Issue #84; rama `fix/urban-context-concurrency`, encadenada sobre #83.
Revisión final y decisiones rutinarias delegadas por el usuario, sin merges.

## Problema

La versión optimista evita sobrescribir una selección concurrente, pero la
excepción de infraestructura se produce al confirmar la transacción. Sin
traducción propia, el futuro endpoint la trataría como un error 500 genérico.

## Criterios de aceptación

1. Dado el mismo evento entregado simultáneamente por cuatro hilos, al confirmar
   las transacciones hay una sola fotografía y tres observaciones, sin fallos ni
   versión incrementada por un enriquecimiento duplicado.
2. Dadas dos transacciones con la misma versión y candidatos distintos, una
   selección se confirma y la otra recibe un conflicto de dominio con estado
   409 y code URBAN_CONTEXT_CONFLICT. La perdedora no sobrescribe a la ganadora.
3. El conflicto se detecta y traduce dentro del servicio P5 mediante flush
   explícito; no se modifica el manejador compartido ni código de P1.
4. Pruebas con PostgreSQL real, barreras acotadas y transacciones separadas;
   sin sleeps ni repositorios simulados. Regresión primero en rojo.
5. Suite completa y fronteras en verde; no se debilitan pruebas anteriores.

## Alcance y contrato

Solo UrbanContextService, excepción propia y pruebas/docs de P5. La API Java
puede lanzar ahora una excepción de dominio 409 ante concurrencia real, coherente
con ADR-0008. No introduce endpoints HTTP ni cambia OpenAPI; la conexión se
mantiene pendiente en #78 hasta integrar P1 #66, como ha pedido el usuario.
Sin migración: se reutiliza @Version y el esquema ya existente de P5.

## Límites

El control cubre transacciones concurrentes sobre la misma versión del servidor.
No añade un protocolo de edición offline ni versionado de una petición HTTP
inexistente. La entrega de eventos puede repetirse; la fotografía es idempotente.
La fuente municipal real sigue pendiente por restricción de red.

## Evidencia

Antes del arreglo: 2 pruebas, 1 fallo. La selección perdedora recibía
ObjectOptimisticLockingFailureException en lugar de una excepción de dominio.
Después: 8 pruebas focalizadas sin fallos; suite completa con 485 pruebas,
0 fallos, 0 errores y BUILD SUCCESS. Java 17 y PostgreSQL 16 real.
