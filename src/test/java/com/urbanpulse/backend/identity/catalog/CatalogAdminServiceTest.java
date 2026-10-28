package com.urbanpulse.backend.identity.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.CategoryRepository;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class CatalogAdminServiceTest {

    @Mock
    private DepartmentRepository departmentRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private CurrentUserService currentUserService;

    private CatalogAdminService service;

    @BeforeEach
    void setUp() {
        service = new CatalogAdminService(departmentRepository, categoryRepository, currentUserService);
    }

    @Test
    void createDepartment_requiresAdminAndStripsName() {
        // given
        when(departmentRepository.saveAndFlush(any(Department.class))).then(AdditionalAnswers.returnsFirstArg());

        // when
        Department created = service.createDepartment("  Cementerios  ");

        // then
        verify(currentUserService).requireAnyRole(Role.ADMIN);
        assertThat(created.getName()).isEqualTo("Cementerios");
        assertThat(created.isActive()).isTrue();
    }

    @Test
    void createDepartment_withoutAdmin_doesNotTouchTheDatabase() {
        // given
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.createDepartment("Cementerios")).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(departmentRepository, categoryRepository);
    }

    @Test
    void createDepartment_withRepeatedName_throwsNameTaken() {
        // given
        when(departmentRepository.saveAndFlush(any(Department.class))).thenThrow(new DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"departments_name_key\""));

        // when / then
        assertThatThrownBy(() -> service.createDepartment("movilidad"))
                .isInstanceOf(DepartmentNameTakenException.class);
    }

    @Test
    void createDepartment_withOtherIntegrityViolation_rethrowsIt() {
        // given
        DataIntegrityViolationException other = new DataIntegrityViolationException("otra restricción");
        when(departmentRepository.saveAndFlush(any(Department.class))).thenThrow(other);

        // when / then
        assertThatThrownBy(() -> service.createDepartment("Cementerios")).isSameAs(other);
    }

    @Test
    void updateDepartment_withNullName_keepsName() {
        // given
        Department department = Department.create("Movilidad");
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(department));
        when(departmentRepository.saveAndFlush(department)).thenReturn(department);

        // when
        Department updated = service.updateDepartment(4L, null);

        // then
        verify(currentUserService).requireAnyRole(Role.ADMIN);
        assertThat(updated.getName()).isEqualTo("Movilidad");
    }

    @Test
    void updateDepartment_withUnknownId_throwsNotFound() {
        // when / then
        assertThatThrownBy(() -> service.updateDepartment(99L, "Otro"))
                .isInstanceOf(DepartmentNotFoundException.class);
    }

    @Test
    void deactivateDepartment_withActiveCategories_throwsInUseAndKeepsItActive() {
        // given
        Department department = Department.create("Movilidad");
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(department));
        when(categoryRepository.existsByDepartmentIdAndActiveTrue(4L)).thenReturn(true);

        // when / then
        assertThatThrownBy(() -> service.deactivateDepartment(4L)).isInstanceOf(DepartmentInUseException.class);
        assertThat(department.isActive()).isTrue();
        verify(currentUserService).requireAnyRole(Role.ADMIN);
    }

    @Test
    void deactivateDepartment_withoutActiveCategories_deactivatesIt() {
        // given
        Department department = Department.create("Movilidad");
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(department));

        // when / then
        assertThat(service.deactivateDepartment(4L).isActive()).isFalse();
        verify(currentUserService).requireAnyRole(Role.ADMIN);
    }

    @Test
    void activateDepartment_requiresAdminAndActivatesIt() {
        // given
        Department department = Department.create("Movilidad");
        department.deactivate();
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(department));

        // when / then
        assertThat(service.activateDepartment(4L).isActive()).isTrue();
        verify(currentUserService).requireAnyRole(Role.ADMIN);
    }
}
