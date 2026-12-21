package com.gunasotrack.integration;

import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Swagger UI and the OpenAPI document: admins only (app.api-docs.public is off in tests), and the API only. */
class ApiDocsIntegrationTest extends IntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void theOpenApiDocumentDescribesEveryApiOperationAndNoPages() throws Exception {
        User admin = createUser(Role.ADMIN);
        String json = mvc.perform(get("/v3/api-docs").with(user(principal(admin))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(json, "$.info.title")).isEqualTo("GunasoTrack API");
        Map<String, Object> paths = JsonPath.read(json, "$.paths");
        assertThat(paths).containsKeys("/api/v1/complaints", "/api/v1/complaints/{id}/transitions",
                "/api/v1/public/track/{ticketNo}", "/api/v1/admin/sla-rules");
        assertThat(paths.keySet()).allMatch(path -> path.startsWith("/api/"));

        // Every operation has a summary, and none asks the caller for the signed-in user as a parameter.
        List<Object> operations = JsonPath.read(json, "$.paths.*.*");
        List<String> summaries = JsonPath.read(json, "$.paths.*.*.summary");
        assertThat(summaries).hasSameSizeAs(operations).doesNotContain("");
        List<String> parameterNames = JsonPath.read(json, "$.paths.*.*.parameters[*].name");
        assertThat(parameterNames).doesNotContain("user", "principal");
    }

    @Test
    void swaggerUiOpensForAdmins() throws Exception {
        User admin = createUser(Role.ADMIN);
        mvc.perform(get("/swagger-ui/index.html").with(user(principal(admin)))).andExpect(status().isOk());
    }

    @Test
    void otherRolesAreRefusedAndVisitorsAreSentToSignIn() throws Exception {
        for (Role role : List.of(Role.CITIZEN, Role.WARD_OFFICER, Role.AUDITOR)) {
            User someone = createUser(role);
            mvc.perform(get("/v3/api-docs").with(user(principal(someone)))).andExpect(status().isForbidden());
            mvc.perform(get("/swagger-ui/index.html").with(user(principal(someone)))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }
}
