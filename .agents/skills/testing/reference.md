# Ejemplos de tests (referencia)

Se omiten los imports. Spring Boot 4 movió las anotaciones de test a módulos propios (por ejemplo, `@WebMvcTest` necesita el starter de test de webmvc), así que deja que el IDE los resuelva. Para mocks de beans se usa `@MockitoBean`; `@MockBean` ya no existe.

## Unitario: tabla de transiciones (lógica pura, sin Spring)

```java
class IncidentStatusTest {

    @ParameterizedTest(name = "{0} → {1} permitido={2}")
    @CsvSource({
        "REPORTED,VALIDATED,true",
        "REPORTED,REJECTED,true",
        "REPORTED,ASSIGNED,false",
        "VALIDATED,ASSIGNED,true",
        "RESOLVED,REOPENED,true",
        "CLOSED,REOPENED,false",
        "REJECTED,VALIDATED,false"
    })
    void canTransitionTo_followsLifecycle(IncidentStatus from, IncidentStatus to, boolean allowed) {
        assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
    }
}
```

## Unitario: `shared.geo` (ADR-0006)

```java
class GeoDistanceTest {

    @Test
    void distance_toItself_isZero() {
        GeoPoint p = new GeoPoint(36.7213, -4.4214);
        assertThat(GeoDistance.distanceMeters(p, p)).isZero();
    }

    @Test
    void distance_isSymmetric() {
        GeoPoint a = new GeoPoint(36.7213, -4.4214), b = new GeoPoint(36.7196, -4.4200);
        assertThat(GeoDistance.distanceMeters(a, b)).isEqualTo(GeoDistance.distanceMeters(b, a));
    }

    @Test
    void oneDegreeOfLatitude_isAbout111195Meters() {
        double d = GeoDistance.distanceMeters(new GeoPoint(36.0, -4.4), new GeoPoint(37.0, -4.4));
        assertThat(d).isCloseTo(111_195.0, within(1.0));
    }
}
```

> **Cálculo para revisar:** sobre un meridiano, Δλ = 0, así que Haversine se reduce a `d = R · Δφ`. Con `R = 6 371 008,8 m` y `Δφ = 1° = π/180 rad`, sale `d ≈ 111 194,9 m`. Por eso la tolerancia de 1 m.

## Web: códigos HTTP, ProblemDetail y seguridad

```java
@WebMvcTest(IncidentLifecycleController.class)
class IncidentLifecycleControllerTest {

    @Autowired MockMvc mvc;
    @MockitoBean LifecycleService lifecycle;

    @Test
    void validate_withoutToken_returns401() throws Exception {
        mvc.perform(post("/api/v1/incidents/7:validate").contentType(APPLICATION_JSON).content("{\"reason\":\"ok\"}"))
           .andExpect(status().isUnauthorized());
    }

    @Test
    void validate_asCitizen_returns403() throws Exception {
        mvc.perform(post("/api/v1/incidents/7:validate")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CITIZEN")))
                .contentType(APPLICATION_JSON).content("{\"reason\":\"ok\"}"))
           .andExpect(status().isForbidden());
    }

    @Test
    void validate_withBlankReason_returns422WithCode() throws Exception {
        mvc.perform(post("/api/v1/incidents/7:validate")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR")))
                .contentType(APPLICATION_JSON).content("{\"reason\":\"\"}"))
           .andExpect(status().is(422))
           .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
           .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }
}
```

La configuración de seguridad tiene que estar presente en el slice, con `@Import(SecurityConfig.class)` si no la carga sola.

## Integración: base de datos real y eventos

Con la estructura vigente (ADR-0001), usa `@SpringBootTest` + el mismo contenedor. `@ApplicationModuleTest` y `Scenario` requieren Spring Modulith (ADR-0003).

```java
@ApplicationModuleTest            // arranca solo el módulo incidents (y sus dependencias)
@Testcontainers
class IncidentsModuleIntegrationTest {   // sufijo *Test: lo ejecuta Surefire sin configurar Failsafe

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired IncidentsService incidents;

    @Test
    void create_publishesIncidentCreated(Scenario scenario) {
        scenario.stimulate(() -> incidents.create(sampleCommand()))
                .andWaitForEventOfType(IncidentCreated.class)
                .toArriveAndVerify(event -> assertThat(event.incidentId()).isNotNull());
    }
}
```

En Testcontainers 2.x, `PostgreSQLContainer` está en `org.testcontainers.postgresql` y ya no es genérica, por eso aquí se usa sin `<?>`. Si todos los tests de integración comparten contenedor, extráelo a una clase base o a un `@TestConfiguration`, para no repetirlo en cada test.

## Arquitectura: fronteras de módulos [si ADR-0003]

```java
class ModularityTests {

    ApplicationModules modules = ApplicationModules.of(BackendApplication.class);

    @Test
    void modulesRespectBoundaries() {
        modules.verify();   // falla si un módulo importa internos de otro o hay ciclos
    }
}
```

## Contrato: instantánea OpenAPI (ADR-0008)

```java
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class OpenApiContractTest {

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired MockMvc mvc;

    @Test
    void openApi_matchesSnapshot() throws Exception {
        String actual = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        Path snapshot = Path.of("docs/api/openapi.json");
        if (Boolean.getBoolean("updateSnapshot") || Files.notExists(snapshot)) {
            Files.writeString(snapshot, actual);   // cambio intencionado: revisa el diff en el PR
        }
        JSONAssert.assertEquals(Files.readString(snapshot), actual, JSONCompareMode.STRICT);
    }
}
```

## Regresión

```java
@Tag("regression")
@Test
void list_withSameCreatedAt_doesNotRepeatItemsAcrossPages() { ... }   // bug: el cursor repetía elementos
```

## Frontend: pantalla con la API simulada (MSW)

```tsx
// src/features/incidents/ReportIncidentPage.test.tsx
const server = setupServer(
  http.post('/api/v1/incidents', () => HttpResponse.json({ id: 1, status: 'REPORTED' }, { status: 201 })),
);
beforeAll(() => server.listen());
afterAll(() => server.close());

it('muestra confirmación tras enviar el reporte', async () => {
  render(<ReportIncidentPage />);
  await userEvent.type(screen.getByLabelText(/título/i), 'Farola rota');
  await userEvent.click(screen.getByRole('button', { name: /enviar/i }));
  expect(await screen.findByText(/incidencia registrada/i)).toBeInTheDocument();
});
```
