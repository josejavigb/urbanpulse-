---
name: backend-module
description: "Convenciones para escribir código backend en UrbanPulse (Spring Boot): estructura de paquetes por módulos de dominio, propiedad por bloque, DTO, controladores REST, errores ProblemDetail, eventos, esquema de BD y permisos. Úsala al crear o modificar clases Java en src/main/java."
---

# Backend: cómo escribir código en un bloque

Antes de empezar, mira "Decisiones" y "Estado de implantación" en `AGENTS.md`. **Vigentes:** ADR-0001 (seguridad), 0003 (módulos), 0005 (Flyway) y 0008 (API). **En propuesta:** 0004 (eventos) se sigue como convención, y 0007 (Spring Security) **no se aplica**. Esta skill marca con **[si 0007]** y **[si 0004]** lo que solo aplica si esas ADR se aceptan.

Flyway y Spring Modulith llegan con el PR de build de P1 (Testcontainers ya está disponible). Hasta entonces, la estructura de módulos ya manda, pero no escribas migraciones ni `ModularityTests`, ni uses `@ApplicationModuleListener`.

## Estructura de paquetes (ADR-0003)

```
com.urbanpulse.backend.<modulo>/        identity | incidents | lifecycle | search | urbancontext | shared
├── <Modulo>Service.java    API pública (paquete raíz): servicio de fachada, eventos y DTO que intercambia con otros módulos
├── web/                    controladores + DTO HTTP
└── domain/                 entidades, repositorios, lógica   (subpaquetes internos: los verifica Spring Modulith)
```

`shared` (errores ProblemDetail, `X-Request-ID`) lo mantiene P1, salvo `shared.geo`, que lo mantiene P5 (ADR-0006).

El código de `Incident` sigue hoy en capas (`controller/`, `service/`, `repository/`, `dto/`, `model/`). Su migración a `incidents/` es la primera tarea de P2 y bloquea el código nuevo de P2. Ningún otro bloque reorganiza código ajeno.

## Reglas

1. **Propiedad:** otro bloque solo llama a tu `Service`. Nadie inyecta el `Repository` de otro bloque. No hay `@ManyToOne` hacia entidades de otro bloque: se guarda el id. Spring Modulith lo verifica en `ModularityTests` cuando esté implantado.
2. **Controlador fino:** valida (`@Valid`), llama al service y devuelve un DTO. Sin lógica de negocio.
3. **La lógica va en el dominio**, testeable sin Spring siempre que se pueda. Por ejemplo, las transiciones de estado son un método del enum, no un `if` en el controlador.
4. `@Transactional` va en el service, nunca en el controlador.
5. **Errores:** lanza excepciones de dominio con un código (`IncidentNotFoundException`, `InvalidStatusTransitionException`). El `@RestControllerAdvice` (de P1, en `shared`) las traduce a ProblemDetail. No construyas respuestas de error a mano.
6. **Tipos:** instantes con `Instant` (UTC); distancias en metros con sufijo (`distanceMeters`). Nunca `double` para cantidades que necesiten precisión exacta.
7. **Geo:** una sola implementación compartida (ADR-0006).
8. **Permisos:** cada endpoint protegido comprueba el rol con el mecanismo de ADR-0001 (JWT manual con `jjwt`). **[si 0007]** `@PreAuthorize("hasRole('…')")`.
9. **Eventos (ADR-0004, en propuesta; se sigue como convención):** se publican con `ApplicationEventPublisher` dentro de la transacción. Se consumen con `@ApplicationModuleListener` cuando P1 implante Spring Modulith; hasta entonces, con `@TransactionalEventListener(phase = AFTER_COMMIT)` + `@Async`. El registro JDBC de publicaciones es **[si 0004]**. Los listeners deben ser idempotentes.
10. **Esquema (ADR-0005):** migración nueva `V<yyyyMMddHHmm>__<modulo>_<desc>.sql`, sin editar nunca una migración ya integrada. Hasta el PR de build de P1, `ddl-auto` sigue en `update`: declara bien las columnas (`nullable`, `length`) en la entidad y no escribas migraciones.
11. **Inyección por constructor**, con campos `final`. Sin `@Autowired` en campos.
12. **Logs** con SLF4J y contexto (`incidentId`). Nunca contraseñas, tokens ni datos personales innecesarios.

## Checklist al añadir un endpoint

- [ ] Ruta, método y códigos según la spec y el ADR-0008 (`/api/v1/...`, `201` + `Location` al crear)
- [ ] DTO `record` de petición y respuesta, con Bean Validation
- [ ] Control de rol
- [ ] Test web: éxito, 422/400, 401, 403 y 404/409 si aplica (skill `testing`)
- [ ] Instantánea OpenAPI regenerada

Ejemplos de código: [references/examples.md](references/examples.md)
