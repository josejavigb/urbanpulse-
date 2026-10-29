package com.urbanpulse.backend.identity.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.urbanpulse.backend.identity.CategoryNameTakenException;
import com.urbanpulse.backend.identity.CategoryNotFoundException;
import com.urbanpulse.backend.identity.CurrentUserService;
import com.urbanpulse.backend.identity.DepartmentInUseException;
import com.urbanpulse.backend.identity.DepartmentNameTakenException;
import com.urbanpulse.backend.identity.DepartmentNotFoundException;
import com.urbanpulse.backend.identity.ForbiddenException;
import com.urbanpulse.backend.identity.InvalidDepartmentException;
import com.urbanpulse.backend.identity.Role;
import com.urbanpulse.backend.identity.domain.Category;
import com.urbanpulse.backend.identity.domain.CategoryRepository;
import com.urbanpulse.backend.identity.domain.Department;
import com.urbanpulse.backend.identity.domain.DepartmentRepository;
import com.urbanpulse.backend.shared.AuditableAction;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class CatalogAdminServiceTest {

    @Mock
    private DepartmentRepository departmentRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private ApplicationEventPublisher events;

    private CatalogAdminService service;

    @BeforeEach
    void setUp() {
        service = new CatalogAdminService(departmentRepository, categoryRepository, currentUserService, events);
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
        verifyNoInteractions(departmentRepository, categoryRepository, events);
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
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(department));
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
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(department));

        // when / then
        assertThat(service.deactivateDepartment(4L).isActive()).isFalse();
        verify(currentUserService).requireAnyRole(Role.ADMIN);
    }

    @Test
    void createCategory_withActiveDepartment_requiresAdminAndCreatesIt() {
        // given
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(Department.create("Movilidad")));
        when(categoryRepository.saveAndFlush(any(Category.class))).then(AdditionalAnswers.returnsFirstArg());

        // when
        Category created = service.createCategory(" Fuentes ", 4L);

        // then
        verify(currentUserService).requireAnyRole(Role.ADMIN);
        assertThat(created.getName()).isEqualTo("Fuentes");
        assertThat(created.getDepartmentId()).isEqualTo(4L);
        assertThat(created.isActive()).isTrue();
    }

    @Test
    void createCategory_withUnknownDepartment_throwsInvalidDepartment() {
        // when / then: el mock no encuentra el departamento
        assertThatThrownBy(() -> service.createCategory("Fuentes", 4L))
                .isInstanceOf(InvalidDepartmentException.class);
        verify(categoryRepository, never()).saveAndFlush(any());
    }

    @Test
    void createCategory_withInactiveDepartment_throwsInvalidDepartment() {
        // given
        Department inactive = Department.create("Movilidad");
        inactive.deactivate();
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(inactive));

        // when / then
        assertThatThrownBy(() -> service.createCategory("Fuentes", 4L))
                .isInstanceOf(InvalidDepartmentException.class);
        verify(categoryRepository, never()).saveAndFlush(any());
    }

    @Test
    void createCategory_withRepeatedName_throwsNameTaken() {
        // given
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(Department.create("Movilidad")));
        when(categoryRepository.saveAndFlush(any(Category.class))).thenThrow(new DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"categories_name_key\""));

        // when / then
        assertThatThrownBy(() -> service.createCategory("alumbrado público", 4L))
                .isInstanceOf(CategoryNameTakenException.class);
    }

    @Test
    void createCategory_withoutAdmin_doesNotTouchTheDatabase() {
        // given
        doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.ADMIN);

        // when / then
        assertThatThrownBy(() -> service.createCategory("Fuentes", 4L)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(departmentRepository, categoryRepository, events);
    }

    @Test
    void updateCategory_withInactiveDepartment_throwsInvalidDepartmentAndKeepsIt() {
        // given
        Category category = Category.create("Fuentes", 4L);
        when(categoryRepository.findById(8L)).thenReturn(Optional.of(category));

        // when / then
        assertThatThrownBy(() -> service.updateCategory(8L, "Otro", 5L))
                .isInstanceOf(InvalidDepartmentException.class);
        assertThat(category.getDepartmentId()).isEqualTo(4L);
        assertThat(category.getName()).isEqualTo("Fuentes");
    }

    @Test
    void updateCategory_withNullFields_keepsThem() {
        // given
        Category category = Category.create("Fuentes", 4L);
        when(categoryRepository.findById(8L)).thenReturn(Optional.of(category));
        when(categoryRepository.saveAndFlush(category)).thenReturn(category);

        // when
        Category updated = service.updateCategory(8L, null, null);

        // then
        verify(currentUserService).requireAnyRole(Role.ADMIN);
        assertThat(updated.getName()).isEqualTo("Fuentes");
        assertThat(updated.getDepartmentId()).isEqualTo(4L);
        verifyNoInteractions(departmentRepository);
    }

    @Test
    void updateCategory_withUnknownId_throwsNotFound() {
        // when / then
        assertThatThrownBy(() -> service.updateCategory(99L, "Otro", null))
                .isInstanceOf(CategoryNotFoundException.class);
    }

    @Test
    void deactivateCategory_requiresAdminAndDeactivatesIt() {
        // given
        Category category = Category.create("Fuentes", 4L);
        when(categoryRepository.findById(8L)).thenReturn(Optional.of(category));

        // when / then
        assertThat(service.deactivateCategory(8L).isActive()).isFalse();
        verify(currentUserService).requireAnyRole(Role.ADMIN);
    }

    @Test
    void activateCategory_withInactiveDepartment_throwsInvalidDepartment() {
        // given
        Category category = Category.create("Fuentes", 4L);
        category.deactivate();
        when(categoryRepository.findById(8L)).thenReturn(Optional.of(category));

        // when / then
        assertThatThrownBy(() -> service.activateCategory(8L)).isInstanceOf(InvalidDepartmentException.class);
        assertThat(category.isActive()).isFalse();
    }

    @Test
    void activateCategory_withActiveDepartment_requiresAdminAndActivatesIt() {
        // given
        Category category = Category.create("Fuentes", 4L);
        category.deactivate();
        when(categoryRepository.findById(8L)).thenReturn(Optional.of(category));
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(Department.create("Movilidad")));

        // when / then
        assertThat(service.activateCategory(8L).isActive()).isTrue();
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

    // --- Registro de auditoría (spec identity/008, criterios 6 y 7)

    @Test
    void createDepartment_publishesCreatedWithAdminAsActor() {
        // given
        when(currentUserService.currentUserId()).thenReturn(1L);
        when(departmentRepository.saveAndFlush(any(Department.class)))
                .then(invocation -> withId(invocation.getArgument(0), 9L));

        // when
        service.createDepartment(" Cementerios ");

        // then
        AuditableAction event = published();
        assertThat(event.actorId()).isEqualTo(1L);
        assertThat(event.action()).isEqualTo("DEPARTMENT_CREATED");
        assertThat(event.resourceType()).isEqualTo("DEPARTMENT");
        assertThat(event.resourceId()).isEqualTo(9L);
        assertThat(event.detail()).isEqualTo("Nombre: 'Cementerios'");
    }

    @Test
    void updateDepartment_withNewName_publishesOldAndNewName() {
        // given
        when(currentUserService.currentUserId()).thenReturn(1L);
        Department department = withId(Department.create("Movilidad"), 4L);
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(department));
        when(departmentRepository.saveAndFlush(department)).thenReturn(department);

        // when
        service.updateDepartment(4L, "Tráfico");

        // then
        AuditableAction event = published();
        assertThat(event.action()).isEqualTo("DEPARTMENT_UPDATED");
        assertThat(event.resourceId()).isEqualTo(4L);
        assertThat(event.detail()).isEqualTo("Nombre: 'Movilidad' → 'Tráfico'");
    }

    @Test
    void updateDepartment_withSameNameOrNoName_publishesNothing() {
        // given
        Department department = withId(Department.create("Movilidad"), 4L);
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(department));
        when(departmentRepository.saveAndFlush(department)).thenReturn(department);

        // when: criterio 7
        service.updateDepartment(4L, " Movilidad ");
        service.updateDepartment(4L, null);

        // then
        verifyNoInteractions(events);
    }

    @Test
    void deactivateAndActivateDepartment_publishOnlyWhenTheyChangeSomething() {
        // given
        when(currentUserService.currentUserId()).thenReturn(1L);
        Department department = withId(Department.create("Movilidad"), 4L);
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(department));
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(department));

        // when: dos bajas y dos reactivaciones seguidas
        service.deactivateDepartment(4L);
        service.deactivateDepartment(4L);
        service.activateDepartment(4L);
        service.activateDepartment(4L);

        // then: criterios 6 y 7, una de cada
        ArgumentCaptor<AuditableAction> captor = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events, times(2)).publishEvent(captor.capture());
        assertThat(captor.getAllValues()).extracting(AuditableAction::action)
                .containsExactly("DEPARTMENT_DEACTIVATED", "DEPARTMENT_ACTIVATED");
        assertThat(captor.getAllValues()).extracting(AuditableAction::detail)
                .containsOnly("Nombre: 'Movilidad'");
    }

    @Test
    void failedDepartmentActions_publishNothing() {
        // given
        when(departmentRepository.saveAndFlush(any(Department.class))).thenThrow(new DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"departments_name_key\""));
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(withId(Department.create("A"), 4L)));
        when(categoryRepository.existsByDepartmentIdAndActiveTrue(4L)).thenReturn(true);

        // when / then: criterio 7, un 409 por nombre y un 409 por categorías activas
        assertThatThrownBy(() -> service.createDepartment("movilidad"))
                .isInstanceOf(DepartmentNameTakenException.class);
        assertThatThrownBy(() -> service.deactivateDepartment(4L)).isInstanceOf(DepartmentInUseException.class);
        verifyNoInteractions(events);
    }

    @Test
    void updateDepartment_withRepeatedName_publishesNothing() {
        // given: rename cambia la entidad antes de guardar, pero el 409 llega antes de publicar
        Department department = withId(Department.create("Movilidad"), 4L);
        when(departmentRepository.findById(4L)).thenReturn(Optional.of(department));
        when(departmentRepository.saveAndFlush(department)).thenThrow(new DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"departments_name_key\""));

        // when / then: criterio 7
        assertThatThrownBy(() -> service.updateDepartment(4L, "Vía pública"))
                .isInstanceOf(DepartmentNameTakenException.class);
        verifyNoInteractions(events);
    }

    @Test
    void updateCategory_withRepeatedNameOrInactiveDepartment_publishesNothing() {
        // given
        Category category = withId(Category.create("Fuentes", 4L), 12L);
        when(categoryRepository.findById(12L)).thenReturn(Optional.of(category));
        when(categoryRepository.saveAndFlush(category)).thenThrow(new DataIntegrityViolationException(
                "duplicate key value violates unique constraint \"categories_name_key\""));

        // when / then: criterio 7, un 409 por nombre y un 422 por departamento inactivo (findForUpdateById vacío)
        assertThatThrownBy(() -> service.updateCategory(12L, "Alumbrado público", null))
                .isInstanceOf(CategoryNameTakenException.class);
        assertThatThrownBy(() -> service.updateCategory(12L, null, 5L))
                .isInstanceOf(InvalidDepartmentException.class);
        verifyNoInteractions(events);
    }

    @Test
    void createCategory_publishesNameAndDepartment() {
        // given
        when(currentUserService.currentUserId()).thenReturn(1L);
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(Department.create("Movilidad")));
        when(categoryRepository.saveAndFlush(any(Category.class)))
                .then(invocation -> withId(invocation.getArgument(0), 12L));

        // when
        service.createCategory("Fuentes", 4L);

        // then
        AuditableAction event = published();
        assertThat(event.action()).isEqualTo("CATEGORY_CREATED");
        assertThat(event.resourceType()).isEqualTo("CATEGORY");
        assertThat(event.resourceId()).isEqualTo(12L);
        assertThat(event.detail()).isEqualTo("Nombre: 'Fuentes'. Departamento: 4");
    }

    @Test
    void updateCategory_withNewNameAndDepartment_publishesBothChanges() {
        // given
        when(currentUserService.currentUserId()).thenReturn(1L);
        Category category = withId(Category.create("Fuentes", 4L), 12L);
        when(categoryRepository.findById(12L)).thenReturn(Optional.of(category));
        when(departmentRepository.findForUpdateById(5L)).thenReturn(Optional.of(Department.create("Parques")));
        when(categoryRepository.saveAndFlush(category)).thenReturn(category);

        // when
        service.updateCategory(12L, "Fuentes ornamentales", 5L);

        // then: criterio 6, el valor anterior y el nuevo de cada campo
        AuditableAction event = published();
        assertThat(event.action()).isEqualTo("CATEGORY_UPDATED");
        assertThat(event.detail()).isEqualTo("Nombre: 'Fuentes' → 'Fuentes ornamentales'. Departamento: 4 → 5");
    }

    @Test
    void updateCategory_withSameValues_publishesNothing() {
        // given
        Category category = withId(Category.create("Fuentes", 4L), 12L);
        when(categoryRepository.findById(12L)).thenReturn(Optional.of(category));
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(Department.create("Movilidad")));
        when(categoryRepository.saveAndFlush(category)).thenReturn(category);

        // when: criterio 7
        service.updateCategory(12L, "Fuentes", 4L);

        // then
        verifyNoInteractions(events);
    }

    @Test
    void deactivateAndActivateCategory_publishOnlyWhenTheyChangeSomething() {
        // given
        when(currentUserService.currentUserId()).thenReturn(1L);
        Category category = withId(Category.create("Fuentes", 4L), 12L);
        when(categoryRepository.findById(12L)).thenReturn(Optional.of(category));
        when(departmentRepository.findForUpdateById(4L)).thenReturn(Optional.of(Department.create("Movilidad")));

        // when
        service.deactivateCategory(12L);
        service.deactivateCategory(12L);
        service.activateCategory(12L);
        service.activateCategory(12L);

        // then
        ArgumentCaptor<AuditableAction> captor = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events, times(2)).publishEvent(captor.capture());
        assertThat(captor.getAllValues()).extracting(AuditableAction::action)
                .containsExactly("CATEGORY_DEACTIVATED", "CATEGORY_ACTIVATED");
    }

    @Test
    void failedCategoryActions_publishNothing() {
        // given: departamento inexistente (422) y categoría inexistente (404)
        // when / then: criterio 7
        assertThatThrownBy(() -> service.createCategory("Fuentes", 99L)).isInstanceOf(InvalidDepartmentException.class);
        assertThatThrownBy(() -> service.deactivateCategory(99L)).isInstanceOf(CategoryNotFoundException.class);
        verifyNoInteractions(events);
    }

    private AuditableAction published() {
        ArgumentCaptor<AuditableAction> captor = ArgumentCaptor.forClass(AuditableAction.class);
        verify(events).publishEvent(captor.capture());
        return captor.getValue();
    }

    private static <T> T withId(T entity, Long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}
