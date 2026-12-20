package com.gunasotrack.unit;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.user.RegistrationForm;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import com.gunasotrack.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T05:00:00Z");

    @Mock
    private UserRepository users;
    @Mock
    private StaffAssignmentRepository assignments;
    @Mock
    private PasswordEncoder passwordEncoder;

    private UserService service;

    @BeforeEach
    void setUp() {
        service = new UserService(users, assignments, passwordEncoder, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static RegistrationForm form(String email, String phone) {
        RegistrationForm form = new RegistrationForm();
        form.setFullName("  Sita Sharma ");
        form.setEmail(email);
        form.setPhone(phone);
        form.setPassword("Secret@123");
        form.setConfirmPassword("Secret@123");
        return form;
    }

    @Test
    void registrationCreatesACitizenWithAHashedPassword() {
        when(passwordEncoder.encode("Secret@123")).thenReturn("bcrypt-hash");
        when(users.saveAndFlush(any(User.class))).thenAnswer(call -> call.getArgument(0));

        service.registerCitizen(form(" Sita@Example.com", "  "));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        User user = saved.getValue();
        assertThat(user.getRole()).isEqualTo(Role.CITIZEN);
        assertThat(user.getEmail()).isEqualTo("sita@example.com");
        assertThat(user.getFullName()).isEqualTo("Sita Sharma");
        assertThat(user.getPhone()).isNull();
        assertThat(user.getPasswordHash()).isEqualTo("bcrypt-hash");
        assertThat(user.getCreatedAt()).isEqualTo(NOW);
        assertThat(user.isActive()).isTrue();
    }

    @Test
    void registrationRefusesAnEmailThatIsAlreadyUsed() {
        when(users.existsByEmail("sita@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.registerCitizen(form("SITA@example.com", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("already exists");
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void aSimultaneousDuplicateRegistrationBecomesABusinessError() {
        when(passwordEncoder.encode(any())).thenReturn("bcrypt-hash");
        when(users.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("uk_users_email"));

        assertThatThrownBy(() -> service.registerCitizen(form("sita@example.com", null)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void meFailsWithNotFoundForAnUnknownUser() {
        when(users.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.me(99L)).isInstanceOf(NotFoundException.class);
    }
}
