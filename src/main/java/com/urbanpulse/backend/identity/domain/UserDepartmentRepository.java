package com.urbanpulse.backend.identity.domain;

import com.urbanpulse.backend.identity.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/**
 * Pertenencias de los técnicos a los departamentos (spec identity/011). Solo cuentan los departamentos activos y
 * los usuarios TECHNICIAN.
 */
public interface UserDepartmentRepository extends JpaRepository<UserDepartment, UserDepartmentId> {

    @Query("""
            select ud.id.departmentId from UserDepartment ud, Department d, User u
            where d.id = ud.id.departmentId and u.id = ud.id.userId
              and ud.id.userId = :userId and d.active = true and u.role = :role
            order by ud.id.departmentId""")
    List<Long> findActiveDepartmentIds(@Param("userId") Long userId, @Param("role") Role role);

    @Query("""
            select ud.id.userId from UserDepartment ud, Department d, User u
            where d.id = ud.id.departmentId and u.id = ud.id.userId
              and ud.id.departmentId = :departmentId and d.active = true and u.role = :role
            order by ud.id.userId""")
    List<Long> findUserIdsInActiveDepartment(@Param("departmentId") Long departmentId, @Param("role") Role role);

    /** Los técnicos de un departamento activo, por nombre (spec identity/014, decisión 9). Vacío si está de baja. */
    @Query("""
            select new com.urbanpulse.backend.identity.domain.TechnicianName(u.id, u.fullName)
            from UserDepartment ud, Department d, User u
            where d.id = ud.id.departmentId and u.id = ud.id.userId
              and ud.id.departmentId = :departmentId and d.active = true and u.role = :role
            order by u.fullName, u.id""")
    List<TechnicianName> findTechniciansInActiveDepartment(@Param("departmentId") Long departmentId,
                                                           @Param("role") Role role);

    /** Los departamentos activos de varios técnicos en una sola consulta, ordenados por nombre (listado y perfil). */
    @Query("""
            select new com.urbanpulse.backend.identity.domain.UserDepartmentName(ud.id.userId, d.id, d.name)
            from UserDepartment ud, Department d, User u
            where d.id = ud.id.departmentId and u.id = ud.id.userId
              and ud.id.userId in :userIds and d.active = true and u.role = :role
            order by d.name, d.id""")
    List<UserDepartmentName> findActiveDepartmentNames(@Param("userIds") Collection<Long> userIds,
                                                       @Param("role") Role role);

    /** Quita al usuario de esos departamentos; sus demás pertenencias se quedan. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from UserDepartment ud where ud.id.userId = :userId and ud.id.departmentId in :departmentIds")
    void deleteMemberships(@Param("userId") Long userId, @Param("departmentIds") Collection<Long> departmentIds);
}
