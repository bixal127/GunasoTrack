package com.gunasotrack.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** What a citizen types on the registration page. */
public class RegistrationForm {

    @NotBlank(message = "Please enter your full name.")
    @Size(max = 120, message = "Please keep your name under 120 characters.")
    private String fullName;

    @NotBlank(message = "Please enter your email address.")
    @Email(message = "Please enter a valid email address.")
    @Size(max = 190, message = "Please keep your email under 190 characters.")
    private String email;

    @Pattern(regexp = "^$|^[0-9+\\- ]{7,20}$", message = "Please enter a phone number of 7 to 20 digits, or leave it empty.")
    private String phone;

    // BCrypt only uses the first 72 bytes of a password.
    @NotBlank(message = "Please choose a password.")
    @Size(min = 8, max = 72, message = "Your password needs 8 to 72 characters.")
    private String password;

    @NotBlank(message = "Please type your password again.")
    private String confirmPassword;

    public boolean passwordsMatch() {
        return password != null && password.equals(confirmPassword);
    }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
}
