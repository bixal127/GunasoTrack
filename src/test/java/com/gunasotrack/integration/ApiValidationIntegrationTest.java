package com.gunasotrack.integration;

import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Bad input gets a 400 ProblemDetail in plain words: no Java class names, no silently empty results. */
class ApiValidationIntegrationTest extends IntegrationTest {

    @Autowired
    private MockMvc mvc;

    private RequestPostProcessor admin;

    @BeforeEach
    void signInAsAdmin() {
        User user = createUser(Role.ADMIN);
        admin = user(principal(user));
    }

    @Test
    void aFilterValueThatCannotBeConvertedIsNamedWithoutJavaDetails() throws Exception {
        mvc.perform(get("/api/v1/complaints?status=FOO&from=yesterday").with(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'status')].message").value("This value is not valid."))
                .andExpect(jsonPath("$.errors[?(@.field == 'from')].message").value("This value is not valid."))
                .andExpect(content().string(not(containsString("java."))))
                .andExpect(content().string(not(containsString("com.gunasotrack"))));
    }

    @Test
    void aBackwardDateRangeIsRefusedByTheListAndTheCsv() throws Exception {
        String backwards = "from=2026-12-10&to=2026-12-01";
        mvc.perform(get("/api/v1/complaints?" + backwards).with(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The start date must be on or before the end date."));
        mvc.perform(get("/api/v1/reports/complaints.csv?" + backwards).with(admin))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("The start date must be on or before the end date."));
    }

    @Test
    void theSearchTextIsLimitedTo100Characters() throws Exception {
        mvc.perform(get("/api/v1/complaints?q=" + "x".repeat(100)).with(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/complaints?q=" + "x".repeat(101)).with(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Search with at most 100 characters."));
    }

    @Test
    void wrongIdsMissingParametersAndUnreadableBodiesAre400() throws Exception {
        mvc.perform(get("/api/v1/complaints/abc").with(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mvc.perform(get("/api/v1/admin/sla-rules").with(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Required parameter 'categoryId' is not present."));
        mvc.perform(post("/api/v1/admin/wards").with(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        mvc.perform(post("/api/v1/admin/wards").with(admin).with(csrf())
                        .contentType(MediaType.TEXT_PLAIN).content("ward"))
                .andExpect(status().isUnsupportedMediaType());
    }
}
