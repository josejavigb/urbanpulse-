package com.urbanpulse.backend.identity.domain;

import com.urbanpulse.backend.identity.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** Miembros de los equipos (spec identity/014). */
public interface TeamMemberRepository extends JpaRepository<TeamMember, TeamMemberId> {

    /**
     * Los miembros de varios equipos en una sola consulta, con su nombre, por equipo y por nombre (decisión 10): el
     * listado de un departamento nunca hace una consulta por equipo.
     */
    @Query("""
            select new com.urbanpulse.backend.identity.domain.TeamMemberName(tm.id.teamId, u.id, u.fullName)
            from TeamMember tm, User u
            where u.id = tm.id.userId and tm.id.teamId in :teamIds
            order by tm.id.teamId, u.fullName, u.id""")
    List<TeamMemberName> findMemberNames(@Param("teamIds") Collection<Long> teamIds);

    /**
     * Los miembros que cuentan para la fachada: equipo activo de un departamento activo, y el miembro sigue siendo
     * técnico de ese departamento (criterios 27 y 28). Ordenados por id.
     */
    @Query("""
            select tm.id.userId from TeamMember tm, Team t, Department d, User u, UserDepartment ud
            where t.id = tm.id.teamId and d.id = t.departmentId and u.id = tm.id.userId
              and ud.id.userId = u.id and ud.id.departmentId = t.departmentId
              and tm.id.teamId = :teamId and t.active = true and d.active = true and u.role = :role
            order by tm.id.userId""")
    List<Long> findActiveMemberIds(@Param("teamId") Long teamId, @Param("role") Role role);

    /**
     * Los equipos de un usuario que cuentan para la fachada, en una sola sentencia: la misma regla que
     * findActiveMemberIds, por usuario en lugar de por equipo (spec identity/014, decisión 11). Ordenados por id.
     */
    @Query("""
            select tm.id.teamId from TeamMember tm, Team t, Department d, User u, UserDepartment ud
            where t.id = tm.id.teamId and d.id = t.departmentId and u.id = tm.id.userId
              and ud.id.userId = u.id and ud.id.departmentId = t.departmentId
              and tm.id.userId = :userId and t.active = true and d.active = true and u.role = :role
            order by tm.id.teamId""")
    List<Long> findActiveTeamIdsOf(@Param("userId") Long userId, @Param("role") Role role);

    /** Los ids de los miembros del equipo, tal como están guardados, ordenados. */
    @Query("select tm.id.userId from TeamMember tm where tm.id.teamId = :teamId order by tm.id.userId")
    List<Long> findMemberIds(@Param("teamId") Long teamId);

    /** Los equipos de esos departamentos, activos o de baja, de los que el usuario es miembro, ordenados por id. */
    @Query("""
            select tm.id.teamId from TeamMember tm, Team t
            where t.id = tm.id.teamId and tm.id.userId = :userId and t.departmentId in :departmentIds
            order by tm.id.teamId""")
    List<Long> findTeamIdsOfUserInDepartments(@Param("userId") Long userId,
                                              @Param("departmentIds") Collection<Long> departmentIds);

    /** Saca al usuario de los equipos de esos departamentos, activos o de baja (decisión 5). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            delete from TeamMember tm where tm.id.userId = :userId
              and tm.id.teamId in (select t.id from Team t where t.departmentId in :departmentIds)""")
    void deleteFromTeamsOfDepartments(@Param("userId") Long userId,
                                      @Param("departmentIds") Collection<Long> departmentIds);

    /** Quita todos los miembros del equipo, antes de guardar los nuevos. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from TeamMember tm where tm.id.teamId = :teamId")
    void deleteByTeamId(@Param("teamId") Long teamId);
}
