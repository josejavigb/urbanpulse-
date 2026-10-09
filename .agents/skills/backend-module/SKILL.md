---
name: backend-module
description: "Convenciones para escribir código backend en UrbanPulse (Spring Boot): estructura de paquetes vigente y propuesta, propiedad por bloque, DTO, controladores REST, errores ProblemDetail, eventos, esquema de BD y permisos. Úsala al crear o modificar clases Java en src/main/java."
---

# Backend: cómo escribir código en un bloque

Antes de empezar, mira la sección "Decisiones" de `AGENTS.md`. **ADR-0001 está vigente**; ADR-0003, 0005 y 0007 están en revisión. Esta skill marca con **[si 0003]**, **[si 0005]** y **[si 0007]** lo que solo aplica cuando esas ADR se acepten.

## Estructura de paquetes

**Vigente (ADR-0001): por capas.** Cada clase lleva el nombre de su entidad:

```
com.urbanpulse.backend/
├── controller/   IncidentController, …        (REST: valida, llama al service, devuelve DTO)
├── service/      IncidentService, …           (lógica de aplicación; API que pueden usar otros bloques)
├── repository/   IncidentRepository, …        (solo lo usa el service de su propio bloque)
├── dto/          IncidentCreateRequest, IncidentResponse, …  (records)
├── model/        Incident, IncidentStatus, …  (entidades JPA y enums)
├── exception/    excepciones de dominio + @RestControllerAdvice (P1)
├── config/ · security/
```

**[si 0003] Por módulos de dominio:**

```
com.urbanpulse.backend.<modulo>/        identity | incidents | lifecycle | search | urbancontext | shared
├── <Modulo>Service.java    API pública + eventos (paquete raíz)
├── web/                    controladores + DTO
└── domain/                 entidades, repositorios, lógica   (subpaquetes internos: lo verifica Spring Modulith)
```

## Reglas (válidas con cualquiera de las dos estructuras)

1. **Propiedad:** otro bloque solo llama a tu `Service`. Nadie inyecta el `Repository` de otro bloque. No hay `@ManyToOne` hacia entidades de otro bloque: se guarda el id.
2. **Controlador fino:** valida (`@Valid`), llama al service y devuelve un DTO. Sin lógica de negocio.
3. **La lógica va en el dominio**, testeable sin Spring siempre que se pueda. Por ejemplo, las transiciones de estado son un método del enum, no un `if` en el controlador.
4. `@Transactional` va en el service, nunca en el controlador.
5. **Errores:** lanza excepciones de dominio con un código (`IncidentNotFoundException`, `InvalidStatusTransitionException`). El `@RestControllerAdvice` (de P1) las traduce a ProblemDetail. No construyas respuestas de error a mano.
6. **Tipos:** instantes con `Instant` (UTC); distancias en metros con sufijo (`distanceMeters`). Nunca `double` para cantidades que necesiten precisión exacta.
7. **Geo:** una sola implementación compartida (ADR-0006).
8. **Permisos:** cada endpoint protegido comprueba el rol con el mecanismo vigente (ADR-0001). **[si 0007]** `@PreAuthorize("hasRole('…')")`.
9. **Eventos (ADR-0004):** se publican con `ApplicationEventPublisher` dentro de la transacción. Se consumen con `@TransactionalEventListener(phase = AFTER_COMMIT)` + `@Async`; **[si 0003]** con `@ApplicationModuleListener`. Los listeners deben ser idempotentes.
10. **Esquema:** hoy `ddl-auto: update`. Declara bien las columnas (`nullable`, `length`) en la entidad. **[si 0005]** Migración nueva `V<yyyyMMddHHmm>__<modulo>_<desc>.sql`, sin editar nunca una migración ya integrada.
11. **Inyección por constructor**, con campos `final`. Sin `@Autowired` en campos.
12. **Logs** con SLF4J y contexto (`incidentId`). Nunca contraseñas, tokens ni datos personales innecesarios.

## Checklist al añadir un endpoint

- [ ] Ruta, método y códigos según la spec y el ADR-0008 (`/api/v1/...`, `201` + `Location` al crear)
- [ ] DTO `record` de petición y respuesta, con Bean Validation
- [ ] Control de rol
- [ ] Test web: éxito, 422/400, 401, 403 y 404/409 si aplica (skill `testing`)
- [ ] Instantánea OpenAPI regenerada

Ejemplos de código: [references/examples.md](references/examples.md)
