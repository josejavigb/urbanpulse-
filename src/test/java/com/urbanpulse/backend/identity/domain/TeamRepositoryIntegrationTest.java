package com.urbanpulse.backend.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanpulse.backend.TestcontainersConfiguration;
import com.urbanpulse.backend.identity.Role;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

// Equipos de técnicos (spec identity/014, criterios 3 y 37). Cada test se deshace al terminar, como el de las
// pertenencias: los departamentos que crea no deben quedar en la base de datos compartida. Que el contexto arranque ya
// prueba que la migración y las entidades coinciden con ddl-auto: validate.
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class TeamRepositoryIntegrationTest {

    @Autowired
    private TeamRepository teams;

    @Autowired
    private TeamMemberRepository members;

    @Autowired
    private UserDepartmentRepository memberships;

    @Autowired
    private UserRepository users;

    @Autowired
    private DepartmentRepository departments;

    @Autowired
    private JdbcTemplate jdbc;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void save_sameNameWithOtherCaseAndSpacesInTheSameDepartment_violatesTheUniqueIndex() {
        // given: criterio 3, lo impone la base de datos
        Long department = department(true);
        teams.saveAndFlush(Team.create(department, "Brigada 1"));

        // when / then: el nombre se guarda sin espacios alrededor y el índice compara lower(name)
        assertThatThrownBy(() -> teams.saveAndFlush(Team.create(department, " brigada 1 ")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("teams_department_name_key");
    }

    @Test
    void save_sameNameInAnotherDepartment_isAllowed() {
        // given
        teams.saveAndFlush(Team.create(department(true), "Brigada 1"));

        // when
        Team other = teams.saveAndFlush(Team.create(department(true), "Brigada 1"));

        // then
        assertThat(other.getId()).isNotNull();
        assertThat(other.isActive()).isTrue();
    }

    @Test
    void saveMember_aNewOneIsPersistedAndALoadedOneIsNotNew() {
        // given: con el id asignado, sin Persistable saveAll haría un merge, con un SELECT antes de cada INSERT
        Long department = department(true);
        Long team = teams.saveAndFlush(Team.create(department, "Brigada")).getId();
        TeamMember member = TeamMember.of(team, technicianIn(department, "Ana"));
        assertThat(member.isNew()).isTrue();

        // when
        members.saveAndFlush(member);
        entityManager.clear();

        // then: persist marca el que se guarda y el que se lee ya no es nuevo
        assertThat(member.isNew()).isFalse();
        assertThat(members.findById(member.getId())).hasValueSatisfying(loaded -> assertThat(loaded.isNew()).isFalse());
    }

    @Test
    void insert_sameMemberTwice_violatesPrimaryKey() {
        // given
        Long department = department(true);
        Long team = teams.saveAndFlush(Team.create(department, "Brigada")).getId();
        Long technician = technicianIn(department, "Ana");
        members.saveAndFlush(TeamMember.of(team, technician));

        // when / then
        assertThatThrownBy(() -> jdbc.update("INSERT INTO team_members (team_id, user_id) VALUES (?, ?)", team,
                technician))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("team_members_pkey");
    }

    @Test
    void findMemberNames_returnsTheMembersOfSeveralTeamsWithTheirNames() {
        // given: decisión 10, dos equipos con sus miembros y un tercero que no se pide
        Long department = department(true);
        Long first = teams.save(Team.create(department, "Primera")).getId();
        Long second = teams.save(Team.create(department, "Segunda")).getId();
        Long other = teams.save(Team.create(department, "Otra")).getId();
        Long zoe = technicianIn(department, "Zoe");
        Long ana = technicianIn(department, "Ana");
        Long luis = technicianIn(department, "Luis");
        members.saveAll(List.of(TeamMember.of(first, zoe), TeamMember.of(first, ana), TeamMember.of(second, luis),
                TeamMember.of(other, ana)));

        // when
        List<TeamMemberName> found = members.findMemberNames(List.of(first, second));

        // then: por equipo y, dentro de cada uno, por nombre
        assertThat(found).containsExactly(new TeamMemberName(first, ana, "Ana"),
                new TeamMemberName(first, zoe, "Zoe"), new TeamMemberName(second, luis, "Luis"));
    }

    @Test
    void findActiveMemberIds_countsOnlyTechniciansStillInTheDepartmentOfAnActiveTeam() {
        // given: tres miembros; a uno se le quitó el departamento por SQL
        Long department = department(true);
        Long team = teams.save(Team.create(department, "Brigada")).getId();
        Long a = technicianIn(department, "A");
        Long b = technicianIn(department, "B");
        Long gone = technicianIn(department, "C");
        members.saveAll(List.of(TeamMember.of(team, a), TeamMember.of(team, b), TeamMember.of(team, gone)));
        members.flush();
        jdbc.update("DELETE FROM user_departments WHERE user_id = ?", gone);

        // when / then
        assertThat(members.findActiveMemberIds(team, Role.TECHNICIAN)).containsExactly(a, b);
    }

    @Test
    void findActiveMemberIds_ofADeactivatedTeamOrOfADeactivatedDepartment_isEmpty() {
        // given
        Long active = department(true);
        Team deactivatedTeam = Team.create(active, "De baja");
        deactivatedTeam.deactivate();
        Long deactivated = teams.save(deactivatedTeam).getId();
        members.save(TeamMember.of(deactivated, technicianIn(active, "A")));
        Long inactiveDepartment = department(true);
        Long teamOfInactive = teams.save(Team.create(inactiveDepartment, "Brigada")).getId();
        members.save(TeamMember.of(teamOfInactive, technicianIn(inactiveDepartment, "B")));
        members.flush();
        jdbc.update("UPDATE departments SET active = false WHERE id = ?", inactiveDepartment);

        // when / then
        assertThat(members.findActiveMemberIds(deactivated, Role.TECHNICIAN)).isEmpty();
        assertThat(members.findActiveMemberIds(teamOfInactive, Role.TECHNICIAN)).isEmpty();
    }

    @Test
    void deleteFromTeamsOfDepartments_removesOnlyThatUserFromTheTeamsOfThoseDepartments() {
        // given: el técnico está en un equipo de A y en uno de B; otro técnico, en el de A
        Long a = department(true);
        Long b = department(true);
        Long teamA = teams.save(Team.create(a, "En A")).getId();
        Long teamB = teams.save(Team.create(b, "En B")).getId();
        Long technician = technicianIn(a, "T");
        memberships.save(UserDepartment.of(technician, b));
        Long other = technicianIn(a, "O");
        members.saveAll(List.of(TeamMember.of(teamA, technician), TeamMember.of(teamB, technician),
                TeamMember.of(teamA, other)));
        members.flush();

        // when
        members.deleteFromTeamsOfDepartments(technician, List.of(a));

        // then
        assertThat(members.findActiveMemberIds(teamA, Role.TECHNICIAN)).containsExactly(other);
        assertThat(members.findActiveMemberIds(teamB, Role.TECHNICIAN)).containsExactly(technician);
    }

    @Test
    void deleteByTeamId_removesAllTheMembersOfThatTeamOnly() {
        // given
        Long department = department(true);
        Long team = teams.save(Team.create(department, "Brigada")).getId();
        Long other = teams.save(Team.create(department, "Otra")).getId();
        Long technician = technicianIn(department, "T");
        members.saveAll(List.of(TeamMember.of(team, technician), TeamMember.of(other, technician)));
        members.flush();

        // when
        members.deleteByTeamId(team);

        // then
        assertThat(members.findActiveMemberIds(team, Role.TECHNICIAN)).isEmpty();
        assertThat(members.findActiveMemberIds(other, Role.TECHNICIAN)).containsExactly(technician);
    }

    @Test
    void findActiveTeamIdsOf_countsOnlyActiveTeamsOfActiveDepartmentsOfTheTechnician() {
        // given: spec identity/014, criterio 39. Un equipo activo, otro de baja y otro de un departamento de baja
        Long department = department(true);
        Long other = department(true);
        Long technician = technicianIn(department, "T");
        memberships.save(UserDepartment.of(technician, other));
        Long active = teams.save(Team.create(department, "Activo")).getId();
        Team deactivatedTeam = Team.create(department, "De baja");
        deactivatedTeam.deactivate();
        Long deactivated = teams.save(deactivatedTeam).getId();
        Long ofInactiveDepartment = teams.save(Team.create(other, "Otro")).getId();
        members.saveAll(List.of(TeamMember.of(active, technician), TeamMember.of(deactivated, technician),
                TeamMember.of(ofInactiveDepartment, technician)));
        members.flush();
        jdbc.update("UPDATE departments SET active = false WHERE id = ?", other);

        // when / then
        assertThat(members.findActiveTeamIdsOf(technician, Role.TECHNICIAN)).containsExactly(active);
    }

    @Test
    void findActiveTeamIdsOf_aUserWithoutTeamsOrNoLongerInTheDepartment_isEmpty() {
        // given: criterio 39, la misma regla que memberIdsOf
        Long department = department(true);
        Long team = teams.save(Team.create(department, "Brigada")).getId();
        Long gone = technicianIn(department, "Ido");
        members.saveAndFlush(TeamMember.of(team, gone));
        jdbc.update("DELETE FROM user_departments WHERE user_id = ?", gone);

        // when / then
        assertThat(members.findActiveTeamIdsOf(gone, Role.TECHNICIAN)).isEmpty();
        assertThat(members.findActiveTeamIdsOf(technicianIn(department, "Sin equipos"), Role.TECHNICIAN)).isEmpty();
    }

    private Long technicianIn(Long departmentId, String fullName) {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        Long id = users.save(User.register(email, "hash", fullName, Role.TECHNICIAN, Instant.now())).getId();
        memberships.save(UserDepartment.of(id, departmentId));
        return id;
    }

    private Long department(boolean active) {
        Department department = Department.create("Departamento " + UUID.randomUUID());
        if (!active) {
            department.deactivate();
        }
        return departments.save(department).getId();
    }
}
