package com.gunasotrack.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The OpenAPI description of /api/v1, shown by Swagger UI at /swagger-ui.html (ADMIN only, see SecurityConfig).
 *
 * <p>The API uses the same session as the pages: sign in at /login first, and send the session's CSRF token in the
 * X-CSRF-TOKEN header on every POST, PUT, PATCH and DELETE (the pages read it from their _csrf meta tag). Errors are
 * ProblemDetail (RFC 9457) bodies.
 */
@Configuration
public class OpenApiConfig {

    static final String SESSION = "session";

    @Bean
    public OpenAPI gunasoTrackOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("GunasoTrack API")
                        .version("v1")
                        .description("""
                                Municipal grievance and service request tracker with SLA escalation.

                                **Signing in:** the API uses the session cookie set by the sign-in page (`/login`). \
                                Every POST, PUT, PATCH and DELETE also needs the session's CSRF token (the `_csrf` \
                                meta tag on any signed-in page) in the `X-CSRF-TOKEN` header.

                                **Errors** are `application/problem+json` (RFC 9457): 400 invalid input, 401 not \
                                signed in, 403 you may see the complaint but not do this, 404 not found or not yours \
                                to see, 409 the status doesn't allow it or someone changed it first (reload and \
                                try again), 429 too many requests.

                                Public tracking (`/api/v1/public/**`) needs no sign-in and is rate limited."""))
                .components(new Components().addSecuritySchemes(SESSION, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE)
                        .name("SESSION")
                        .description("Session cookie from signing in at /login")))
                .addSecurityItem(new SecurityRequirement().addList(SESSION));
    }
}
