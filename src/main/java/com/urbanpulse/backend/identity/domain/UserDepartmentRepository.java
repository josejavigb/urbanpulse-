package com.urbanpulse.backend.identity.domain;

import com.urbanpulse.backend.identity.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from UserDepartment ud where ud.id.userId = :userId")
    void deleteAllByUserId(@Param("userId") Long userId);
}
