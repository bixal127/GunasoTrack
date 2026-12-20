package com.gunasotrack.integration;

import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Error responses as a real HTTP client sees them. These need a running server: MockMvc does not perform the
 * servlet container's error dispatch to /error, which is where API errors become ProblemDetail JSON.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorResponseIntegrationTest extends IntegrationTest {

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", "application/json")
                .GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void anUnauthenticatedApiCallGetsA401ProblemDetail() throws Exception {
        HttpResponse<String> response = get("/api/v1/me");

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.body())
                .contains("\"status\":401")
                .contains("Sign in to use this endpoint.")
                .contains("\"instance\":\"/api/v1/me\"");
    }

    @Test
    void anUnknownPublicApiPathGetsA404ProblemDetail() throws Exception {
        HttpResponse<String> response = get("/api/v1/public/does-not-exist");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.body()).contains("\"status\":404");
    }

    @Test
    void anUnknownPageGetsTheCustomErrorPage() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/track/nothing/here"))
                .header("Accept", "text/html").GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("Page not found").doesNotContain("Whitelabel");
    }

    @Test
    void aPhotoOverTheServerLimitGetsA413ProblemDetail() throws Exception {
        // A signed-in citizen with a real session and CSRF token, as a browser would have.
        User citizen = createUser(Role.CITIZEN);
        HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        String loginPage = browser.send(HttpRequest.newBuilder(uri("/login")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body();
        String form = "email=" + citizen.getEmail() + "&password=" + PASSWORD + "&_csrf=" + csrfIn(loginPage, "value");
        browser.send(HttpRequest.newBuilder(uri("/login")).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.discarding());
        String token = csrfIn(browser.send(HttpRequest.newBuilder(uri("/complaints/new")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body(), "content");

        // One 6 MB "photo": over the 5 MB limit that the server itself enforces.
        String boundary = "----gunasotrack-test";
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"complaint\"\r\n"
                + "Content-Type: application/json\r\n\r\n{}\r\n"
                + "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"photos\"; filename=\"big.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(new byte[6 * 1024 * 1024]);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpResponse<String> response = browser.send(HttpRequest.newBuilder(uri("/api/v1/complaints"))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .header("X-CSRF-TOKEN", token)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("Each photo can be at most 5 MB.");
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    /** The CSRF token from a page: the sign-in form's hidden field (value=...) or the layout's meta tag (content=...). */
    private static String csrfIn(String html, String attribute) {
        Matcher m = Pattern.compile("name=\"_csrf\" " + attribute + "=\"([^\"]+)\"").matcher(html);
        assertThat(m.find()).as("CSRF token on the page").isTrue();
        return m.group(1);
    }
}
