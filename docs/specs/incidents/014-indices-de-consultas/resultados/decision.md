# Decisión de índices (paso 4 del plan)

Datos: línea base de `10000-antes.md`, `100000-antes.md` y `1000000-antes.md`, más una prueba de los candidatos en una copia de la plantilla de 100.000 incidencias. La prueba se hizo mientras se cargaba el millón, así que sus tiempos son solo orientativos; lo que cuenta de ella es la forma del plan. Las cifras que deciden el criterio 4 son las del paso 6 (`<tamaño>-despues.md`).

## Línea base en 100.000 incidencias

| Consulta | Plan | Mediana |
|---|---|---:|
| C1 bandeja, primera página | Seq Scan + Sort | 46 ms (genérico 60 ms) |
| C1 con filtros | Seq Scan + Sort | 30 ms |
| C1 con cursor | Seq Scan + Sort | 43 ms (genérico 60 ms) |
| C2 mapa, caja del centro | Seq Scan + Sort | 37 ms |
| C2 mapa, toda la ciudad | Seq Scan + Sort | 56 ms (genérico 69 ms) |
| C3 duplicados | Seq Scan | 29 ms |
| C4 y C5 | Index Scan o Bitmap | < 0,5 ms |

Entre 10.000 y 100.000 incidencias, C1, C2 y C3 crecen unas diez veces: el coste es lineal con el tamaño de la tabla. C4 y C5 ya tienen índice y no cambian. En 1.000.000, C1 tarda de 150 a 400 ms, C2 de 160 a 500 ms y C3 170 ms, todas con `Seq Scan`. Los últimos minutos de esa medición coincidieron con tests de integración en el mismo equipo: sus tiempos pueden estar algo inflados.

## Candidatos probados

| Candidato | Efecto en el plan |
|---|---|
| Columna `priority_rank` (decisión 2) e índice `(priority_rank, created_at, id)` | C1 primera página y con cursor y C2 con plan a medida pasan a `Index Scan` en el orden del índice, sin `Sort`: PostgreSQL para en la fila 21 o 501. C1 lo usa también con el plan genérico |
| Índice `(created_at)` | C3 pasa a `Bitmap Heap Scan` por la ventana de 30 días. C1 con filtro de fechas lo usa como `Bitmap Heap Scan` + `Sort` de pocas filas |
| Índice `(latitude, longitude)` | Con el plan genérico de C2 en la caja del centro pasa a `Index Scan` + `Sort`. Pendiente de confirmar en el paso 6 |
| C1 y C2 con `Specification` (decisión 3) | Sin efecto en el plan genérico de C2: aun sin los filtros opcionales sigue en `Seq Scan` + `Sort`, porque el plan genérico tampoco conoce la caja ni el límite, que también son parámetros |

## Decisión

- **Entran** la columna generada `priority_rank` y los índices `(priority_rank, created_at, id)` y `(created_at)`. Hay que cambiar el `ORDER BY` de C1 y C2, y el filtro del cursor de C1, para que usen `priority_rank` en lugar del `CASE`. Los resultados y el contrato no cambian, y el test del paso 5 lo comprueba. Revisión de @Javier-Hernando, porque la bandeja y el mapa son de `search`.
- **A prueba** `(latitude, longitude)`: se queda solo si en el paso 6 cumple el criterio 4 en 100.000 incidencias o más.
- **No entra** la reescritura con `Specification` (decisión 3): no mejora el plan genérico.
- **Plan genérico de C2:** sigue en `Seq Scan`. En la aplicación no se espera, porque con `plan_cache_mode = auto` PostgreSQL solo pasa al plan genérico si su coste estimado no supera el de los planes a medida, y aquí lo supera. Se anota como riesgo en la spec.
