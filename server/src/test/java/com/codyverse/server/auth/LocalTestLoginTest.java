package com.codyverse.server.auth;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.local-test-login.enabled=true", "server.address=127.0.0.1",
        "app.web-origin=http://localhost:5173", "app.api-base-url=http://localhost:8080",
        "spring.security.oauth2.client.registration.discord.client-id=test-client",
        "spring.security.oauth2.client.registration.discord.client-secret=test-secret",
        "app.discord.guild-id=1"
})
class LocalTestLoginTest {

    private static final String ORIGIN = "http://localhost:5173";
    private static final String LOGIN = "/api/dev/login";
    private final String name = "p3-" + UUID.randomUUID().toString().substring(0, 13);
    private final String otherName = name + "-2";

    @Value("${local.server.port}")
    private int port;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void removeTestUsers() {
        jdbc.update("DELETE FROM users WHERE discord_user_id IN (?, ?)", "test:" + name, "test:" + otherName);
    }

    @Test
    void createsPersistentIdentitiesWithIndependentHttpAndWebSocketSessions() throws Exception {
        try (var first = client(); var second = client(); var other = client()) {
            String playerId = login(first, name);
            String previousCookie = cookie(first);
            assertThat(login(first, name)).isEqualTo(playerId);
            assertThat(cookie(first)).isNotEqualTo(previousCookie);
            try (var old = client()) {
                var stale = HttpRequest.newBuilder(http("/api/session"))
                        .header("Cookie", "JSESSIONID=" + previousCookie).build();
                assertThat(send(old, stale).statusCode()).isEqualTo(401);
            }

            assertThat(login(second, name)).isEqualTo(playerId);
            String otherId = login(other, otherName);
            assertThat(otherId).isNotEqualTo(playerId);
            assertThat(List.of(cookie(first), cookie(second), cookie(other))).doesNotHaveDuplicates();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE discord_user_id = ?",
                    Long.class, "test:" + name)).isEqualTo(1L);

            assertThat(send(first, HttpRequest.newBuilder(http("/api/session/activity"))
                    .POST(HttpRequest.BodyPublishers.noBody()).build()).statusCode()).isEqualTo(403);
            assertThat(postWithCsrf(first, "/api/session/activity").statusCode()).isEqualTo(200);
            jdbc.update("UPDATE users SET avatar_id = ? WHERE id = ?", "harbor-spirit", Long.parseLong(playerId));
            var a = new CloseListener();
            var b = new CloseListener();
            WebSocket firstSocket = connect(first, a);
            WebSocket secondSocket = null;
            try {
                a.snapshot.get(5, TimeUnit.SECONDS);
                secondSocket = connect(second, b);
                b.snapshot.get(5, TimeUnit.SECONDS);
                a.replaced.get(5, TimeUnit.SECONDS);
                a.closed.get(5, TimeUnit.SECONDS);
                assertThat(postWithCsrf(first, "/logout").statusCode()).isEqualTo(204);
                assertThat(getApi(first, "/api/session").statusCode()).isEqualTo(401);
                assertThat(getApi(second, "/api/session").statusCode()).isEqualTo(200);
                assertThat(getApi(other, "/api/session").statusCode()).isEqualTo(200);
                assertThat(b.closed.isDone()).isFalse();
                assertThat(postWithCsrf(second, "/logout").statusCode()).isEqualTo(204);
                b.closed.get(5, TimeUnit.SECONDS);
                assertThat(postWithCsrf(other, "/logout").statusCode()).isEqualTo(204);
            } finally {
                firstSocket.abort();
                if (secondSocket != null) {
                    secondSocket.abort();
                }
            }
        }
    }

    @Test
    void rejectsInvalidUserNamesAndRequestsOutsideLocalOrigin(
            @Autowired WebApplicationContext context, @Autowired FilterChainProxy security) throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        for (String invalid : new String[]{"{}", "{\"testUser\":\"\"}", "{\"testUser\":\"test:123\"}",
                "{\"testUser\":\"UPPERCASE\"}"}) {
            mvc.perform(post(LOGIN).header("Origin", ORIGIN).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        String body = "{\"testUser\":\"" + name + "\"}";
        mvc.perform(post(LOGIN).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(LOGIN).header("Origin", "https://other.example").contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post(LOGIN).header("Origin", ORIGIN).contentType("application/json").content(body)
                        .with(request -> {
                            request.setRemoteAddr("192.0.2.1");
                            return request;
                        }))
                .andExpect(status().isForbidden());
        mvc.perform(get(LOGIN)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE discord_user_id = ?",
                Long.class, "test:" + name)).isZero();
    }

    private String login(HttpClient client, String testUser) throws Exception {
        var response = send(client, HttpRequest.newBuilder(http(LOGIN))
                .header("Origin", ORIGIN).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"testUser\":\"" + testUser + "\"}")).build());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().allValues("Set-Cookie")).anySatisfy(value ->
                assertThat(value).contains("JSESSIONID=", "HttpOnly", "SameSite=Lax"));
        var login = json.readTree(response.body());
        var current = getApi(client, "/api/session");
        assertThat(current.statusCode()).isEqualTo(200);
        assertThat(json.readTree(current.body())).isEqualTo(login);
        assertThat(login.get("displayName").asString()).isEqualTo(testUser);
        return login.get("playerId").asString();
    }

    private HttpClient client() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    private String cookie(HttpClient client) {
        var manager = (CookieManager) client.cookieHandler().orElseThrow();
        return manager.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue();
    }

    private URI http(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> send(HttpClient client, HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> getApi(HttpClient client, String path) throws Exception {
        return send(client, HttpRequest.newBuilder(http(path)).build());
    }

    private HttpResponse<String> postWithCsrf(HttpClient client, String path) throws Exception {
        var csrf = json.readTree(getApi(client, "/api/csrf").body());
        return send(client, HttpRequest.newBuilder(http(path)).POST(HttpRequest.BodyPublishers.noBody())
                .header(csrf.get("headerName").asString(), csrf.get("token").asString()).build());
    }

    private WebSocket connect(HttpClient client, CloseListener listener) throws Exception {
        return client.newWebSocketBuilder().header("Origin", ORIGIN)
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/harbor"), listener).get(5, TimeUnit.SECONDS);
    }

    private static class CloseListener implements WebSocket.Listener {
        private final CompletableFuture<Void> closed = new CompletableFuture<>();
        private final CompletableFuture<Void> snapshot = new CompletableFuture<>();
        private final CompletableFuture<Void> replaced = new CompletableFuture<>();
        private final StringBuilder text = new StringBuilder();

        @Override
        public void onOpen(WebSocket socket) {
            socket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                String type = new ObjectMapper().readTree(text.toString()).path("type").asString();
                switch (type) {
                    case "HARBOR_SNAPSHOT" -> snapshot.complete(null);
                    case "SESSION_REPLACED" -> replaced.complete(null);
                }
                text.setLength(0);
            }
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
            closed.complete(null);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void onError(WebSocket socket, Throwable error) {
            closed.completeExceptionally(error);
        }
    }
}
