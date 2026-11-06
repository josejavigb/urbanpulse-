// Posiciones de Málaga para las incidencias de la demo (spec identity/010, criterio 4). Son puntos alrededor del
// centro aproximado de cada distrito municipal, sin pasar de 700 m, lejos de la costa. No es geometría del dominio
// (esa vive en el backend, shared.geo): solo se generan coordenadas verosímiles.

/** Recuadro del término municipal de Málaga: ninguna posición generada sale de aquí. */
export const MALAGA_BOUNDS = { minLatitude: 36.64, maxLatitude: 36.80, minLongitude: -4.60, maxLongitude: -4.30 }

export const DISTRICTS = [
  { name: 'Centro', latitude: 36.7225, longitude: -4.4220 },
  { name: 'Málaga Este', latitude: 36.7255, longitude: -4.3700 },
  { name: 'Ciudad Jardín', latitude: 36.7400, longitude: -4.4230 },
  { name: 'Bailén-Miraflores', latitude: 36.7330, longitude: -4.4400 },
  { name: 'Palma-Palmilla', latitude: 36.7480, longitude: -4.4330 },
  { name: 'Cruz de Humilladero', latitude: 36.7180, longitude: -4.4430 },
  { name: 'Carretera de Cádiz', latitude: 36.7055, longitude: -4.4500 },
  { name: 'Churriana', latitude: 36.6710, longitude: -4.5000 },
  { name: 'Campanillas', latitude: 36.7280, longitude: -4.5370 },
  { name: 'Puerto de la Torre', latitude: 36.7430, longitude: -4.4800 },
  { name: 'Teatinos-Universidad', latitude: 36.7200, longitude: -4.4750 },
]

const METERS_PER_DEGREE_LATITUDE = 111_320
const MAX_DISTRICT_RADIUS_METERS = 700

/** El punto a `meters` metros de otro, en la dirección `bearing` (radianes). Aproximación plana: vale para metros. */
export function offset(point, meters, bearing) {
  const metersPerDegreeLongitude = METERS_PER_DEGREE_LATITUDE * Math.cos((point.latitude * Math.PI) / 180)
  return {
    latitude: round(point.latitude + (meters * Math.cos(bearing)) / METERS_PER_DEGREE_LATITUDE),
    longitude: round(point.longitude + (meters * Math.sin(bearing)) / metersPerDegreeLongitude),
  }
}

/**
 * Un punto de un distrito al azar, a menos de 700 m de su centro y repartido por igual en todo ese círculo. Concentrarlo
 * en el centro amontonaba las incidencias y la detección de duplicados (100 m) las emparejaba casi todas.
 */
export function randomPlace(random) {
  const district = random.pick(DISTRICTS)
  const meters = MAX_DISTRICT_RADIUS_METERS * Math.sqrt(random.next())
  return { district: district.name, ...offset(district, meters, random.next() * 2 * Math.PI) }
}

/** Un punto a entre 5 y 25 m de otro: el de una incidencia casi repetida (criterio 5). */
export function nearbyPlace(random, point) {
  return offset(point, random.int(5, 25), random.next() * 2 * Math.PI)
}

/** Cómo se indicó la posición: casi siempre en el mapa o con el GPS; accuracyMeters solo con GPS (spec incidents/003). */
export function locationSource(random) {
  return random.chance(0.6)
    ? { locationSource: 'GPS', accuracyMeters: random.int(4, 35) }
    : { locationSource: 'MAP' }
}

export function insideMalaga({ latitude, longitude }) {
  return latitude >= MALAGA_BOUNDS.minLatitude && latitude <= MALAGA_BOUNDS.maxLatitude
    && longitude >= MALAGA_BOUNDS.minLongitude && longitude <= MALAGA_BOUNDS.maxLongitude
}

function round(value) {
  return Math.round(value * 1e6) / 1e6
}
