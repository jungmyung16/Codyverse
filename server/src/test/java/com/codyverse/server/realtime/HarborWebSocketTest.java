package com.codyverse.server.realtime;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.auth.service.DiscordOAuth2UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "server.servlet.session.cookie.secure=false",
        "app.web-origin=https://web.example",
        "spring.security.oauth2.client.registration.discord.client-id=test-client",
        "spring.security.oauth2.client.registration.discord.client-secret=test-secret"
})
class HarborWebSocketTest {
    private static final String ORIGIN = "https://web.example";
    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");
    private static final String EXPIRED = "{\"type\":\"SESSION_EXPIRED\",\"payload\":{}}";

    @Value("${local.server.port}")
    private int port;
    @MockitoBean
    private Clock clock;
    @MockitoBean(name = "sessionScheduler")
    private ThreadPoolTaskScheduler scheduler;
    @MockitoBean(name = "authorizationCodeTokenClient")
    private OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokens;
    @MockitoBean
    private DiscordOAuth2UserService profiles;

    private final BlockingQueue<Runnable> timers = new LinkedBlockingQueue<>();

    @BeforeEach
    void setup() {
        hour(0);
        when(scheduler.schedule(any(Runnable.class), any(Instant.class))).thenAnswer(call -> {
            timers.add(call.getArgument(0));
            return mock(ScheduledFuture.class);
        });
        when(tokens.getTokenResponse(any())).thenReturn(OAuth2AccessTokenResponse.withToken("test")
                .tokenType(OAuth2AccessToken.TokenType.BEARER).expiresIn(3600).build());
        when(profiles.loadUser(any())).thenReturn(new CodyversePrincipal(42, "항구"));
    }

    @Test
    void requiresLoginAndAllowedOrigin() throws Exception {
        try (var client = client()) {
            rejected(client, ORIGIN, 401);
            login(client);
            rejected(client, "https://other.example", 403);
            rejected(client, null, 403);
            hour(8);
            rejected(client, ORIGIN, 401);
        }
    }

    @Test
    void logoutClosesOnlySocketsOfThatLogin() throws Exception {
        try (var first = client(); var second = client()) {
            login(first);
            login(second);
            var a = connect(first);
            var b = connect(first);
            var other = connect(second);
            post(first, "/logout");
            a.expect("closed");
            b.expect("closed");
            assertThat(other.events).isEmpty();
            post(second, "/logout");
            other.expect("closed");
        }
    }

    @Test
    void idleExpirySendsNoticeBeforeClosingWithoutFurtherRequests() throws Exception {
        try (var client = client()) {
            login(client);
            var socket = connect(client);
            hour(7);
            socket.connection.sendPing(ByteBuffer.wrap(new byte[]{1})).get(5, TimeUnit.SECONDS);
            socket.expect("pong");
            fire(8);
            socket.expect(EXPIRED);
            socket.expect("closed");
        }
    }

    @Test
    void activityExtendsConnectionOnlyUntilAbsoluteLimit() throws Exception {
        try (var client = client()) {
            login(client);
            var socket = connect(client);
            for (int activity : new int[]{7, 14, 21}) {
                hour(activity);
                post(client, "/api/session/activity");
                fire(activity + 1);
                assertThat(socket.events).isEmpty();
            }
            verify(scheduler).schedule(any(Runnable.class), eq(START.plus(24, ChronoUnit.HOURS)));
            fire(24);
            socket.expect(EXPIRED);
            socket.expect("closed");
        }
    }

    private void hour(int hour) {
        when(clock.instant()).thenReturn(START.plus(hour, ChronoUnit.HOURS));
    }

    private void fire(int hour) {
        hour(hour);
        timers.remove().run();
    }

    private HttpClient client() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    private URI http(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(http(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private void login(HttpClient client) throws Exception {
        var redirect = get(client, "/oauth2/authorization/discord").headers().firstValue("Location").orElseThrow();
        var state = UriComponentsBuilder.fromUriString(redirect).build().getQueryParams().getFirst("state");
        var result = get(client, "/login/oauth2/code/discord?code=test&state=" + state);
        assertThat(result.headers().firstValue("Location")).contains(ORIGIN + "/?auth=ok");
    }

    private void post(HttpClient client, String path) throws Exception {
        var csrf = new ObjectMapper().readTree(get(client, "/api/csrf").body());
        var request = HttpRequest.newBuilder(http(path)).POST(HttpRequest.BodyPublishers.noBody())
                .header(csrf.get("headerName").asString(), csrf.get("token").asString()).build();
        assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isBetween(200, 299);
    }

    private void rejected(HttpClient client, String origin, int status) {
        var error = assertThrows(ExecutionException.class, () -> open(client, origin, new Listener()));
        var handshake = (WebSocketHandshakeException) error.getCause();
        assertThat(handshake.getResponse().statusCode()).isEqualTo(status);
    }

    private Listener connect(HttpClient client) throws Exception {
        var listener = new Listener();
        open(client, ORIGIN, listener);
        return listener;
    }

    private void open(HttpClient client, String origin, Listener listener) throws Exception {
        var builder = client.newWebSocketBuilder();
        if (origin != null) {
            builder.header("Origin", origin);
        }
        listener.connection = builder.buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/harbor"), listener)
                .get(5, TimeUnit.SECONDS);
    }

    private static class Listener implements WebSocket.Listener {
        WebSocket connection;
        final BlockingQueue<String> events = new LinkedBlockingQueue<>();

        @Override
        public CompletionStage<?> onPong(WebSocket socket, ByteBuffer data) {
            events.add("pong");
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            events.add(data.toString());
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int status, String reason) {
            events.add("closed");
            return null;
        }

        void expect(String event) throws InterruptedException {
            assertThat(events.poll(5, TimeUnit.SECONDS)).isEqualTo(event);
        }
    }
}
