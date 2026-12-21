package com.gunasotrack.config;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * First layer of security: who may call which URL. The second layer is record-level: services check that the
 * caller may see or change a particular complaint ({@code @EnableMethodSecurity} turns on {@code @PreAuthorize}).
 *
 * <p>Pages use form login with a session cookie; the JavaScript on those pages calls /api/v1 with the same session
 * and sends the CSRF token in a header. API calls that fail authentication get a 401/403 ProblemDetail
 * (through ErrorPageController) instead of a redirect to the sign-in page.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final String[] STAFF_ROLES = {"FIELD_STAFF", "WARD_OFFICER", "DEPARTMENT_HEAD", "ADMIN", "AUDITOR"};

    /** Swagger UI and the OpenAPI document. */
    private static final String[] API_DOCS = {"/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**"};

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   @Value("${app.api-docs.public:false}") boolean apiDocsPublic) throws Exception {
        RequestMatcher api = PathPatternRequestMatcher.withDefaults().matcher("/api/**");

        // The API docs are for admins, unless app.api-docs.public opens them (local development, a public demo).
        http.authorizeHttpRequests(auth -> {
            if (apiDocsPublic) {
                auth.requestMatchers(API_DOCS).permitAll();
            } else {
                auth.requestMatchers(API_DOCS).hasRole("ADMIN");
            }
        });

        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/login", "/register", "/error",
                                "/css/**", "/js/**", "/images/**", "/favicon.svg",
                                "/track", "/track/**", "/api/v1/public/**",
                                // Photos decide per file (public "after" photos, otherwise access-checked).
                                "/api/v1/attachments/**",
                                "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        // Auditors are read-only but may see every setting.
                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/**").hasAnyRole("ADMIN", "AUDITOR")
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/staff/reports").hasAnyRole("DEPARTMENT_HEAD", "ADMIN", "AUDITOR")
                        .requestMatchers("/staff/**").hasAnyRole(STAFF_ROLES)
                        .requestMatchers("/complaints/new", "/complaints/mine").hasRole("CITIZEN")
                        .anyRequest().authenticated())
                .formLogin(form -> form
                        .loginPage("/login")
                        .usernameParameter("email")
                        .defaultSuccessUrl("/dashboard", false)
                        .failureHandler(loginFailureHandler())
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/login?logout")
                        .permitAll())
                .exceptionHandling(ex -> ex
                        // API: plain 401 (rendered as ProblemDetail by ErrorPageController), never a redirect.
                        .defaultAuthenticationEntryPointFor(
                                (request, response, e) -> response.sendError(HttpServletResponse.SC_UNAUTHORIZED), api)
                        // Everything else (whatever its Accept header): the sign-in page.
                        .defaultAuthenticationEntryPointFor(new LoginUrlAuthenticationEntryPoint("/login"), AnyRequestMatcher.INSTANCE)
                        // Pages and API alike: 403 goes to ErrorPageController (error page or ProblemDetail).
                        .accessDeniedHandler(new AccessDeniedHandlerImpl()));
        return http.build();
    }

    /** Different messages for a wrong password, a locked account and a deactivated account. */
    private static AuthenticationFailureHandler loginFailureHandler() {
        return (request, response, exception) -> {
            String reason = switch (exception) {
                case LockedException e -> "locked";
                case DisabledException e -> "disabled";
                default -> "error";
            };
            response.sendRedirect(request.getContextPath() + "/login?" + reason);
        };
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
