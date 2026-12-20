package com.gunasotrack.integration;

import com.gunasotrack.config.DemoDataSeeder;
import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@TestPropertySource(properties = "app.seed-demo-data=true")
class DemoDataSeederIntegrationTest extends IntegrationTest {

    @Autowired
    private DemoDataSeeder seeder;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;

    @Test
    void everyDemoAccountExistsAndCanSignIn() throws Exception {
        for (DemoDataSeeder.DemoAccount account : DemoDataSeeder.DEMO_ACCOUNTS) {
            User user = users.findByEmail(account.email()).orElseThrow();
            assertThat(user.getRole()).isEqualTo(account.role());
        }
        mvc.perform(formLogin("/login").userParameter("email")
                        .user("officer.ward5@gunasotrack.test").password(DemoDataSeeder.DEMO_PASSWORD))
                .andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    void theSixCategoriesHaveVersion1OfTheirSlaRule() {
        Integer rules = jdbc.queryForObject("""
                select count(*) from sla_rules r join categories c on c.id = r.category_id
                 where r.version = 1 and c.name in ('Water pipe burst / no water', 'Streetlight not working',
                       'Garbage not collected', 'Drain blocked / flooding', 'Road pothole / damage',
                       'Stray animals / public nuisance')
                """, Integer.class);
        assertThat(rules).isEqualTo(6);

        Integer waterFirstResponse = jdbc.queryForObject("""
                select r.first_response_minutes from sla_rules r join categories c on c.id = r.category_id
                 where c.name = 'Water pipe burst / no water' and r.version = 1
                """, Integer.class);
        assertThat(waterFirstResponse).isEqualTo(240);
    }

    @Test
    void wardOfficersCoverTheirOwnWardOnly() {
        Integer otherWards = jdbc.queryForObject("""
                select count(*) from staff_assignments a
                  join users u on u.id = a.user_id
                  join wards w on w.id = a.ward_id
                 where u.email = 'officer.ward5@gunasotrack.test' and w.ward_no <> 5
                """, Integer.class);
        assertThat(otherWards).isZero();
    }

    @Test
    void runningTheSeederAgainAddsNothing() throws Exception {
        long usersBefore = users.count();
        long wardsBefore = wards.count();
        Integer rulesBefore = jdbc.queryForObject("select count(*) from sla_rules", Integer.class);

        seeder.run(new DefaultApplicationArguments());

        assertThat(users.count()).isEqualTo(usersBefore);
        assertThat(wards.count()).isEqualTo(wardsBefore);
        assertThat(jdbc.queryForObject("select count(*) from sla_rules", Integer.class)).isEqualTo(rulesBefore);
    }

    @Test
    void theSignInPageListsTheDemoAccounts() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("citizen@gunasotrack.test")));
    }
}
