package com.knowledgegap.backend.controller;

import com.knowledgegap.backend.model.Department;
import com.knowledgegap.backend.model.User;
import com.knowledgegap.backend.repository.DepartmentRepository;
import com.knowledgegap.backend.repository.UserRepository;
import com.knowledgegap.backend.security.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {
    @Mock
    private UserRepository userRepository;

    @Mock
    private DepartmentRepository departmentRepository;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private AuthController controller;

    @Test
    void listsOnlyHrManagedDepartmentNames() {
        Department department = new Department();
        department.setName("Engineering");
        when(departmentRepository.findAllByOrderByNameAsc()).thenReturn(List.of(department));

        var response = controller.availableDepartments();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(List.of("Engineering"), response.getBody());
    }

    @Test
    void rejectsEmployeeRegistrationForUnknownDepartment() {
        when(departmentRepository.findByNameIgnoreCase("Unknown")).thenReturn(Optional.empty());

        var response = controller.registerUser(registration("ROLE_EMPLOYEE", "Unknown"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void storesCanonicalHrDepartmentForEmployee() {
        Department department = new Department();
        department.setName("Engineering");
        when(departmentRepository.findByNameIgnoreCase("engineering")).thenReturn(Optional.of(department));
        when(userRepository.findByEmail("employee@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("password123")).thenReturn("encoded");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var response = controller.registerUser(registration("ROLE_EMPLOYEE", "engineering"));
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertEquals("Engineering", saved.getValue().getDepartment());
    }

    @Test
    void requiresAnHrDepartmentForDepartmentHeadRegistration() {
        when(departmentRepository.findByNameIgnoreCase("Engineering")).thenReturn(Optional.empty());

        var response = controller.registerUser(registration("ROLE_DEPARTMENT_HEAD", "Engineering"));

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void ignoresDepartmentForManagerRegistration() {
        when(userRepository.findByEmail("manager@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("password123")).thenReturn("encoded");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var response = controller.registerUser(registration("ROLE_MANAGER", "Engineering"));
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertNull(saved.getValue().getDepartment());
        verify(departmentRepository, never()).findByNameIgnoreCase(any(String.class));
    }

    @Test
    void createsInitialHrAccountWithoutDepartment() {
        ReflectionTestUtils.setField(controller, "hrSetupKey", "one-time-key");
        when(userRepository.findAll()).thenReturn(List.of());
        when(userRepository.findByEmail("hr@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("long-enough-password")).thenReturn("encoded");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            if (saved.getId() == null) saved.setId(1L);
            return saved;
        });

        var response = controller.setupInitialHr(
                "one-time-key",
                Map.of("email", "hr@example.com", "password", "long-enough-password", "department", "Engineering"));
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository, org.mockito.Mockito.times(2)).save(saved.capture());

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertNull(saved.getAllValues().get(1).getDepartment());
    }

    private Map<String, String> registration(String role, String department) {
        return Map.of(
                "email", role.equals("ROLE_MANAGER") ? "manager@example.com" : "employee@example.com",
                "password", "password123",
                "requestedRole", role,
                "department", department);
    }
}
