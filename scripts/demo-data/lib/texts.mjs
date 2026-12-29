// Textos de la demo (spec identity/010, criterio 5): nombres de personas y títulos, descripciones, motivos y comentarios
// que tienen sentido para la categoría de cada incidencia. Las categorías se reconocen por una palabra de su nombre, para
// no depender de sus ids.

const FIRST_NAMES = [
  'María', 'Carmen', 'Ana', 'Laura', 'Lucía', 'Marta', 'Paula', 'Elena', 'Sara', 'Rocío', 'Pilar', 'Isabel', 'Cristina',
  'Antonio', 'José', 'Manuel', 'Francisco', 'David', 'Juan', 'Javier', 'Daniel', 'Carlos', 'Miguel', 'Pablo', 'Sergio',
  'Alejandro', 'Raúl', 'Álvaro', 'Adrián', 'Nuria', 'Irene', 'Alba', 'Andrea', 'Rafael', 'Fernando', 'Luis',
]

const SURNAMES = [
  'García', 'Rodríguez', 'González', 'Fernández', 'López', 'Martínez', 'Sánchez', 'Pérez', 'Gómez', 'Martín', 'Jiménez',
  'Ruiz', 'Hernández', 'Díaz', 'Moreno', 'Muñoz', 'Álvarez', 'Romero', 'Navarro', 'Torres', 'Domínguez', 'Vázquez',
  'Ramos', 'Gil', 'Serrano', 'Blanco', 'Molina', 'Morales', 'Ortega', 'Delgado', 'Castro', 'Rubio', 'Marín', 'Cortés',
]

const STREETS = [
  'calle Larios', 'la Alameda Principal', 'la avenida de Andalucía', 'calle Carretería', 'el paseo del Parque',
  'la avenida de Velázquez', 'calle Mármoles', 'la avenida Juan XXIII', 'calle Victoria', 'el paseo marítimo de El Palo',
  'la avenida de Carlos Haya', 'calle Héroe de Sostoa', 'la plaza de la Merced', 'calle Cuarteles', 'la avenida de Europa',
  'calle Mauricio Moro', 'la avenida de la Rosaleda', 'calle Ayala', 'la avenida de Plutarco', 'calle Pacífico',
]

// Por categoría: títulos (cortos, como los escribe la gente) y una frase de detalle para la descripción
const TOPICS = [
  {
    match: 'agua',
    titles: ['Fuga de agua en la acera', 'Alcantarilla atascada', 'Tapa de alcantarilla suelta', 'Charco permanente por una tubería rota', 'Mal olor de la red de saneamiento'],
    details: ['Sale agua sin parar desde hace días.', 'Cuando llueve se inunda todo el paso.', 'La tapa se mueve al pisarla y es peligrosa.', 'Huele fatal, sobre todo por la tarde.'],
  },
  {
    match: 'alumbrado',
    titles: ['Farola apagada', 'Varias farolas sin luz', 'Farola que parpadea', 'Farola inclinada', 'Cables al aire en una farola'],
    details: ['Por la noche la calle queda muy oscura.', 'Lleva así varias noches.', 'Da sensación de inseguridad al volver a casa.', 'La tapa de la base está abierta.'],
  },
  {
    match: 'calzada',
    titles: ['Bache en la calzada', 'Baldosas levantadas', 'Socavón junto al paso de peatones', 'Bordillo roto', 'Grieta grande en la acera'],
    details: ['Los coches dan un golpe al pasar.', 'Ya se ha tropezado más de una persona mayor.', 'Con las sillas de ruedas no se puede pasar.', 'Cada día está más grande.'],
  },
  {
    match: 'limpieza',
    titles: ['Calle sin barrer', 'Restos de botellón', 'Hojas acumuladas que tapan el imbornal', 'Pintadas en la fachada', 'Excrementos en la acera'],
    details: ['Hace semanas que no pasa el servicio de limpieza.', 'Hay cristales rotos por el suelo.', 'El fin de semana empeora mucho.', 'Da muy mala imagen a la zona.'],
  },
  {
    match: 'mobiliario',
    titles: ['Banco roto', 'Papelera arrancada', 'Marquesina con el cristal roto', 'Fuente pública sin agua', 'Valla de protección caída'],
    details: ['Le faltan tablas y tiene clavos salientes.', 'Está tirada en el suelo desde el fin de semana.', 'Hay cristales en la parada.', 'Los niños se acercan y es peligroso.'],
  },
  {
    match: 'parques',
    titles: ['Árbol con una rama a punto de caer', 'Columpio roto', 'Césped sin regar', 'Raíces que levantan el suelo', 'Seto que invade la acera'],
    details: ['Con el viento se mueve mucho.', 'Los niños siguen usándolo aunque está roto.', 'Está todo seco desde hace semanas.', 'Obliga a bajar a la calzada para pasar.'],
  },
  {
    match: 'residuos',
    titles: ['Contenedor desbordado', 'Contenedor quemado', 'Muebles abandonados junto al contenedor', 'Contenedor de vidrio lleno', 'Contenedor sin tapa'],
    details: ['La basura se acumula alrededor.', 'Huele muy mal y salen insectos.', 'Lleva ahí más de una semana.', 'Los gatos rompen las bolsas.'],
  },
  {
    match: 'señal',
    titles: ['Semáforo apagado', 'Señal de stop caída', 'Paso de peatones borrado', 'Semáforo en ámbar intermitente', 'Espejo de cruce roto'],
    details: ['Los coches no respetan el paso.', 'El cruce es muy peligroso en hora punta.', 'Casi no se ve la pintura.', 'Lleva así desde la tormenta.'],
  },
]

export const GENERIC = {
  titles: ['Desperfecto en la vía pública', 'Problema en el barrio', 'Elemento urbano dañado'],
  details: ['Lo he visto esta mañana al pasar.', 'Los vecinos llevan tiempo quejándose.'],
}

const REASONS = {
  validate: ['Datos correctos.', 'Ubicación y descripción comprobadas.', 'Coincide con otros avisos de la zona.', 'Foto y descripción suficientes.'],
  reject: ['No es competencia municipal: es una zona privada.', 'Ya está resuelto al revisar la zona.', 'La descripción no permite localizar el problema.', 'No corresponde a la vía pública.'],
  requestInfo: ['¿Puedes indicar el número de portal más cercano?', '¿Puedes adjuntar una foto del desperfecto?', '¿Desde cuándo ocurre?', '¿Afecta a toda la calle o solo a un tramo?'],
  reply: ['Está frente al número 14, junto a la farmacia.', 'Desde hace una semana más o menos.', 'Solo al tramo entre los dos pasos de peatones.', 'Ya he añadido una foto, gracias.'],
  assign: ['Corresponde a su departamento.', 'Asignada según la categoría.', 'Prioridad del distrito esta semana.'],
  priority: ['Riesgo para los peatones.', 'Afecta a una zona con mucho tránsito.', 'Hay colegios cerca.', 'Puede esperar a la ronda semanal.', 'Varias quejas de vecinos.'],
  resolve: ['Reparado y comprobado en el lugar.', 'Sustituida la pieza dañada.', 'Limpieza completa de la zona.', 'Ajuste realizado; funciona con normalidad.'],
  close: ['Comprobado en la zona: está arreglado.', 'La reparación aguanta después de una semana.', 'Revisado con la foto del técnico.', 'Sin nuevos avisos en la zona.'],
  reopen: ['Sigue igual que antes.', 'Se ha vuelto a romper a los pocos días.', 'Solo se arregló una parte.'],
  staffComment: ['Revisado en la ronda de esta mañana.', 'Pendiente de material para la reparación.', 'Se programa la intervención para esta semana.', 'Zona señalizada mientras se repara.'],
}

/** El tema de una categoría por una palabra de su nombre, o el genérico si ninguna encaja. */
export function topicFor(categoryName) {
  const name = categoryName.toLowerCase()
  return TOPICS.find(topic => name.includes(topic.match)) ?? GENERIC
}

export function personName(random) {
  return `${random.pick(FIRST_NAMES)} ${random.pick(SURNAMES)} ${random.pick(SURNAMES)}`
}

/** Título y descripción de una incidencia de esa categoría, con una calle de Málaga como referencia. */
export function incidentText(random, categoryName) {
  const topic = topicFor(categoryName)
  const title = random.pick(topic.titles)
  return { title, description: `${title} en ${random.pick(STREETS)}. ${random.pick(topic.details)}` }
}

/** El título de una casi repetida: lo escribe otra persona, con otras palabras parecidas. */
export function duplicateTitle(random, title) {
  return random.pick([title, `${title} otra vez`, `${title} (sigue igual)`, `Aviso: ${title.toLowerCase()}`])
}

/** Un motivo o un comentario: validate, reject, requestInfo, reply, assign, priority, resolve, reopen o staffComment. */
export function reason(random, kind) {
  return random.pick(REASONS[kind])
}
