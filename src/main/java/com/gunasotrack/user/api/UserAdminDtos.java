package com.gunasotrack.user.api;

import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** Request and response bodies of the users admin API. Password hashes are never returned. */
public final class UserAdminDtos {

    static final String PHONE = "^$|^[0-9+\\- ]{7,20}$";

    private UserAdminDtos() {
    }

    public record UserCreateRequest(
            @NotBlank(message = "Enter the full name.") @Size(max = 120) String fullName,
            @NotBlank(message = "Enter the email address.") @Email(message = "Enter a valid email address.")
            @Size(max = 190) String email,
            @Pattern(regexp = PHONE, message = "Enter 7 to 20 digits, or leave it empty.") String phone,
            @NotNull(message = "Choose a role.") Role role,
            // The administrator hands this first password over; BCrypt uses at most 72 bytes.
            @NotBlank(message = "Enter a first password.") @Size(min = 8, max = 72, message = "Use 8 to 72 characters.")
            String password) {
    }

    /** The email address is the sign-in name and does not change. */
    public record UserUpdateRequest(
            @NotBlank(message = "Enter the full name.") @Size(max = 120) String fullName,
            @Pattern(regexp = PHONE, message = "Enter 7 to 20 digits, or leave it empty.") String phone,
            @NotNull(message = "Choose a role.") Role role,
            @NotNull Boolean active) {
    }

    public record UserResponse(Long id, String fullName, String email, String phone, Role role, String roleLabel,
                               boolean active, boolean locked, Instant createdAt) {
        public static UserResponse from(User u, Instant now) {
            return new UserResponse(u.getId(), u.getFullName(), u.getEmail(), u.getPhone(), u.getRole(),
                    u.getRole().getLabel(), u.isActive(), u.isLocked(now), u.getCreatedAt());
        }
    }
}
