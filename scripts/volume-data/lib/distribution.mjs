// Reparto de la carga por SQL (spec incidents/010, decisión 4 y "Datos"), en un solo sitio. El SQL lo recibe entero en
// la variable de psql "distribution", y entra en la huella de dataset_info: cualquier cambio aquí da otros datos y otra
// huella. Las listas son pares [valor, proporción] en orden: el SQL reparte cada lista con esas proporciones exactas.
//
// El bloque entre las marcas es JSON estricto: VolumeDataIntegrationTest lo lee de este fichero, porque el CI del
// backend no tiene Node. distribution.test.mjs comprueba que sigue siéndolo.

/* distribution:begin */
const DISTRIBUTION_JSON = {
  "scriptVersion": "1",
  "weekdayShare": 0.75,
  "workingHoursShare": 0.85,
  "workingHours": [8, 21],
  "finalStatus": [
    ["CLOSED", 0.55], ["REJECTED", 0.1], ["RESOLVED", 0.08], ["REOPENED", 0.02],
    ["IN_PROGRESS", 0.08], ["ASSIGNED", 0.07], ["VALIDATED", 0.05], ["REPORTED", 0.05]
  ],
  "ageWeight": 0.6,
  "rejectedFromValidatedShare": 0.4,
  "reopenedShareOfResolved": 0.04,
  "autoCloseShare": 0.4,
  "autoCloseDays": 7,
  "autoCloseHourUtc": 3,
  "categories": [
    ["Limpieza viaria", 0.3], ["Residuos y contenedores", 0.2], ["Calzada y aceras", 0.15],
    ["Alumbrado público", 0.12], ["Mobiliario urbano", 0.08], ["Parques y jardines", 0.07],
    ["Agua y alcantarillado", 0.05], ["Señalización y semáforos", 0.03]
  ],
  "districts": [
    ["Carretera de Cádiz", 0.2, 36.696, -4.453], ["Cruz de Humilladero", 0.14, 36.715, -4.45],
    ["Centro", 0.13, 36.7213, -4.4214], ["Este", 0.12, 36.723, -4.38],
    ["Bailén-Miraflores", 0.1, 36.733, -4.433], ["Teatinos-Universidad", 0.09, 36.721, -4.48],
    ["Ciudad Jardín", 0.06, 36.738, -4.416], ["Palma-Palmilla", 0.06, 36.744, -4.439],
    ["Puerto de la Torre", 0.05, 36.747, -4.48], ["Campanillas", 0.03, 36.73, -4.545],
    ["Churriana", 0.02, 36.664, -4.502]
  ],
  "districtRadiusMeters": 1500,
  "locationSource": [["GPS", 0.7], ["MAP", 0.25], ["MANUAL", 0.05]],
  "priority": [["LOW", 0.35], ["MEDIUM", 0.4], ["HIGH", 0.2], ["URGENT", 0.05]],
  "unreadShare": 0.2,
  "unreadRecencyWeight": 0.7,
  "duplicateShare": 0.03,
  "duplicateStatus": [["PENDING", 0.5], ["CONFIRMED", 0.3], ["REJECTED", 0.2]],
  "users": {
    "incidentsPerCitizen": 10,
    "minCitizens": 50,
    "operators": 10,
    "technicians": 30,
    "devCitizenIncidents": 50
  },
  "gapHours": {
    "VALIDATE": [1, 72], "REJECT": [1, 72], "ASSIGN": [1, 48], "START": [2, 96],
    "RESOLVE": [4, 240], "CLOSE": [1, 120], "REOPEN": [1, 120]
  }
}
/* distribution:end */

function deepFreeze(value) {
  if (value && typeof value === 'object') {
    for (const item of Object.values(value)) deepFreeze(item)
    Object.freeze(value)
  }
  return value
}

export const DISTRIBUTION = deepFreeze(DISTRIBUTION_JSON)

/** Las listas de pares [valor, proporción] del reparto: cada una suma 1. */
export const SHARE_LISTS = ['finalStatus', 'categories', 'districts', 'locationSource', 'priority', 'duplicateStatus']
