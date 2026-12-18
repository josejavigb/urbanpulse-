package com.urbanpulse.backend.incidents;

import java.util.Collection;
import java.util.Set;

/**
 * Ámbito del técnico sobre las incidencias (spec incidents/011). La define {@code incidents} y la implementa
 * {@code lifecycle}, dueño de las asignaciones, así que {@code incidents} no depende de {@code lifecycle}.
 * <p>
 * {@code incidents} solo la consulta cuando el actor es {@code TECHNICIAN}. Contrato para quien la implemente:
 * <ul>
 *   <li>Lee la asignación vigente, las pertenencias a departamentos y los miembros de los equipos en cada llamada, sin
 *   caché: una reasignación o un cambio de equipo cuenta en la siguiente petición.</li>
 *   <li>Si una consulta falla, lanza la excepción. Nunca responde "sin ámbito" ni "todo" por un error.</li>
 *   <li>Una incidencia sin asignación vigente no la ve ningún técnico.</li>
 * </ul>
 * Mientras {@code lifecycle} no la implemente, {@code incidents} registra una implementación por defecto que no deja
 * ver ni aportar nada (criterio 7).
 */
public interface TechnicianIncidentAccess {

    /** Ids que admite como mucho cada llamada a {@link #visibleAmong}: un lote del mapa, {@code limit + 1}. */
    int MAX_IDS_PER_CALL = IncidentMapCriteria.MAX_LIMIT + 1;

    /**
     * Indica si el técnico puede ver la incidencia: detalle, comentarios, evidencias y mapa. La ve si la asignación
     * vigente es de alguno de sus departamentos activos. Un id que no existe da {@code false}, sin excepción.
     */
    boolean canSee(Long technicianId, Long incidentId);

    /**
     * Devuelve las incidencias del lote que el técnico puede ver, con la misma regla que {@link #canSee}. El
     * resultado es un subconjunto de {@code incidentIds}; el orden lo conserva quien llama. Un id que no existe queda
     * fuera del resultado, sin excepción.
     *
     * @throws IllegalArgumentException si el lote tiene más de {@link #MAX_IDS_PER_CALL} ids
     */
    Set<Long> visibleAmong(Long technicianId, Collection<Long> incidentIds);

    /**
     * Indica si el técnico puede aportar comentarios y evidencias a una incidencia que ve (criterio 6):
     * <ul>
     *   <li>después de {@code :start}, solo quien la empezó;</li>
     *   <li>antes, el técnico designado o un miembro actual del equipo designado;</li>
     *   <li>antes, y asignada solo al departamento, nadie.</li>
     * </ul>
     * Un id que no existe da {@code false}, sin excepción.
     */
    boolean canContribute(Long technicianId, Long incidentId);
}
