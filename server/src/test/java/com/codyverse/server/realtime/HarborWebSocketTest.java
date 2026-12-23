package com.codyverse.server.realtime;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.auth.service.DiscordOAuth2UserService;
import com.codyverse.server.avatar.dto.Equipment;
import com.codyverse.server.avatar.dto.Appearance;
import com.codyverse.server.avatar.event.AvatarEquipmentSaved;
import com.codyverse.server.avatar.service.AvatarEquipmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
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

    @Value("${local.server.port}")
    private int port;
    @MockitoBean
    private Clock clock;
    @MockitoBean(name = "sessionScheduler")
    private ThreadPoolTaskScheduler scheduler;
    @MockitoBean(name = "harborGraceScheduler")
    private ThreadPoolTaskScheduler graceScheduler;
    @MockitoBean(name = "authorizationCodeTokenClient")
    private OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokens;
    @MockitoBean
    private DiscordOAuth2UserService profiles;
    @MockitoBean
    private AvatarEquipmentService equipment;
    @Autowired
    private HarborWebSocketHandler handler;

    private final BlockingQueue<Runnable> timers = new LinkedBlockingQueue<>();

    @BeforeEach
    void setup() {
        hour(0);
        when(scheduler.schedule(any(Runnable.class), any(Instant.class))).thenAnswer(call -> {
            timers.add(call.getArgument(0));
            return mock(ScheduledFuture.class);
        });
        when(graceScheduler.schedule(any(Runnable.class), any(Instant.class))).thenAnswer(call -> {
            timers.add(call.getArgument(0));
            return mock(ScheduledFuture.class);
        });
        when(tokens.getTokenResponse(any())).thenReturn(OAuth2AccessTokenResponse.withToken("test")
                .tokenType(OAuth2AccessToken.TokenType.BEARER).expiresIn(3600).build());
        when(profiles.loadUser(any())).thenReturn(new CodyversePrincipal(42, "항구"),
                new CodyversePrincipal(43, "산책자"));
        when(equipment.getAppearance(anyLong())).thenReturn(new Appearance("harbor-spirit", Equipment.EMPTY));
    }

    @AfterEach
    void clearHarbor() {
        handler.shutdown();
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
            a.expectType("HARBOR_SNAPSHOT");
            var b = connect(first);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("SESSION_REPLACED");
            a.expect("closed");
            var other = connect(second);
            other.expectType("HARBOR_SNAPSHOT");
            b.expectType("PLAYER_JOINED");
            post(first, "/logout");
            b.expect("closed");
            assertThat(other.expectType("PLAYER_LEFT").path("playerId").asString()).isEqualTo("42");
            assertThat(get(second, "/api/session").statusCode()).isEqualTo(200);
            post(second, "/logout");
            other.expect("closed");
        }
    }

    @Test
    void idleExpirySendsNoticeBeforeClosingWithoutFurtherRequests() throws Exception {
        try (var client = client()) {
            login(client);
            var socket = connect(client);
            socket.expectType("HARBOR_SNAPSHOT");
            hour(7);
            socket.connection.sendPing(ByteBuffer.wrap(new byte[]{1})).get(5, TimeUnit.SECONDS);
            socket.expect("pong");
            fire(8);
            socket.expectType("SESSION_EXPIRED");
            socket.expect("closed");
        }
    }

    @Test
    void activityExtendsConnectionOnlyUntilAbsoluteLimit() throws Exception {
        try (var client = client()) {
            login(client);
            var socket = connect(client);
            socket.expectType("HARBOR_SNAPSHOT");
            for (int activity : new int[]{7, 14, 21}) {
                hour(activity);
                post(client, "/api/session/activity");
                fire(activity + 1);
                assertThat(socket.events).isEmpty();
            }
            verify(scheduler).schedule(any(Runnable.class), eq(START.plus(24, ChronoUnit.HOURS)));
            fire(24);
            socket.expectType("SESSION_EXPIRED");
            socket.expect("closed");
        }
    }

    @Test
    void joinsMovesCorrectsAndWavesUsingAuthenticatedIdentity() throws Exception {
        try (var first = client(); var second = client()) {
            login(first);
            login(second);
            var a = connect(first);
            JsonNode snapshot = a.expectType("HARBOR_SNAPSHOT");
            JsonNode self = snapshot.path("self");
            assertThat(snapshot.path("players").size()).isZero();
            assertThat(self.path("playerId").asString()).isEqualTo("42");
            assertThat(self.path("equipment").path("hat").isNull()).isTrue();
            assertThat(self.path("equipment").path("faceAccessory").isNull()).isTrue();
            assertThat(self.path("equipment").path("handheld").isNull()).isTrue();
            var b = connect(second);
            JsonNode otherSnapshot = b.expectType("HARBOR_SNAPSHOT");
            assertThat(otherSnapshot.path("players").get(0)).isEqualTo(self);
            assertThat(otherSnapshot.path("self").path("x").asDouble()).isNotEqualTo(self.path("x").asDouble());
            a.expectType("PLAYER_JOINED");

            double x = self.path("x").asDouble();
            double y = self.path("y").asDouble() - 8;
            when(clock.instant()).thenReturn(START.plusMillis(100));
            a.send(move(x, y, true, 1));
            JsonNode moved = b.expectType("PLAYER_MOVED");
            assertThat(moved.path("playerId").asString()).isEqualTo("42");
            assertThat(moved.path("y").asDouble()).isEqualTo(y);
            a.send(move(x, y - 100, true, 2));
            JsonNode correction = a.expectType("POSITION_CORRECTED");
            assertThat(correction.path("seq").asLong()).isEqualTo(2);
            assertThat(correction.path("y").asDouble()).isEqualTo(y);
            a.send(move(x, y, false, 1));
            a.send(move(x, y, false, 3));
            assertThat(b.expectType("PLAYER_MOVED").path("moving").asBoolean()).isFalse();
            a.send("{invalid");
            assertThat(a.expectType("ERROR").path("code").asString()).isEqualTo("INVALID_MESSAGE");
            a.send("{\"type\":\"WAVE\",\"payload\":{}}");
            assertThat(a.expectType("WAVE").path("playerId").asString()).isEqualTo("42");
            assertThat(b.expectType("WAVE").path("playerId").asString()).isEqualTo("42");
            a.send("{\"type\":\"LEAVE\",\"payload\":{}}");
            a.expect("closed");
            b.expectType("PLAYER_LEFT");
            assertThat(get(first, "/api/session").statusCode()).isEqualTo(200);
            post(first, "/logout");
            post(second, "/logout");
            b.expect("closed");
        }
    }

    @Test
    void reconnectsBeforeDeadlineAndIgnoresOldGraceTimer() throws Exception {
        try (var first = client(); var second = client()) {
            login(first);
            login(second);
            timers.clear();
            var a = connect(first);
            JsonNode self = a.expectType("HARBOR_SNAPSHOT").path("self");
            var b = connect(second);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");
            double x = self.path("x").asDouble();
            double y = self.path("y").asDouble() - 8;
            when(clock.instant()).thenReturn(START.plusMillis(100));
            a.send(move(x, y, true, 1));
            b.expectType("PLAYER_MOVED");
            a.connection.abort();
            assertThat(b.expectType("PLAYER_MOVED").path("moving").asBoolean()).isFalse();
            Runnable staleTimer = timers.poll(5, TimeUnit.SECONDS);
            assertThat(staleTimer).isNotNull();
            when(clock.instant()).thenReturn(START.plusSeconds(4));
            when(equipment.getAppearance(42L)).thenReturn(new Appearance("baby-seal", new Equipment("hat_sailor", null, null)));
            handler.equipmentSaved(new AvatarEquipmentSaved(42L));
            JsonNode changed = b.expectType("EQUIPMENT_CHANGED");
            assertThat(changed.path("playerId").asString()).isEqualTo("42");
            assertThat(changed.path("avatarId").asString()).isEqualTo("baby-seal");
            assertThat(changed.path("equipment").path("hat").asString()).isEqualTo("hat_sailor");
            var resumed = connect(first);
            JsonNode resumedSelf = resumed.expectType("HARBOR_SNAPSHOT").path("self");
            assertThat(resumedSelf.path("y").asDouble()).isEqualTo(y);
            assertThat(resumedSelf.path("moving").asBoolean()).isFalse();
            assertThat(resumedSelf.path("avatarId").asString()).isEqualTo("baby-seal");
            assertThat(resumedSelf.path("equipment").path("hat").asString()).isEqualTo("hat_sailor");
            when(clock.instant()).thenReturn(START.plusSeconds(6));
            staleTimer.run();
            resumed.send(move(x, y, false, 0));
            b.expectType("PLAYER_MOVED");
            post(first, "/logout");
            resumed.expect("closed");
            b.expectType("PLAYER_LEFT");
            post(second, "/logout");
            b.expect("closed");
        }
    }

    @Test
    void expiresGraceAtFiveSecondsEvenWhenTimerHasNotRun() throws Exception {
        try (var first = client(); var second = client()) {
            login(first);
            login(second);
            timers.clear();
            var a = connect(first);
            a.expectType("HARBOR_SNAPSHOT");
            var b = connect(second);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");
            a.connection.abort();
            Runnable timer = timers.poll(5, TimeUnit.SECONDS);
            assertThat(timer).isNotNull();
            when(clock.instant()).thenReturn(START.plusSeconds(5));
            var fresh = connect(first);
            fresh.expectType("HARBOR_SNAPSHOT");
            b.expectType("PLAYER_LEFT");
            b.expectType("PLAYER_JOINED");
            timer.run();
            post(first, "/logout");
            fresh.expect("closed");
            b.expectType("PLAYER_LEFT");
            post(second, "/logout");
            b.expect("closed");
        }
    }

    @Test
    void logoutDuringGraceRemovesAvatarImmediately() throws Exception {
        try (var first = client(); var second = client()) {
            login(first);
            login(second);
            timers.clear();
            var a = connect(first);
            a.expectType("HARBOR_SNAPSHOT");
            var b = connect(second);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");
            a.connection.abort();
            Runnable timer = timers.poll(5, TimeUnit.SECONDS);
            assertThat(timer).isNotNull();
            post(first, "/logout");
            b.expectType("PLAYER_LEFT");
            when(clock.instant()).thenReturn(START.plusSeconds(5));
            timer.run();
            b.send("{\"type\":\"WAVE\",\"payload\":{}}");
            b.expectType("WAVE");
            post(second, "/logout");
            b.expect("closed");
        }
    }

    @Test
    void graceTimerRemovesAvatarWithoutAnotherConnection() throws Exception {
        try (var first = client(); var second = client()) {
            login(first);
            login(second);
            timers.clear();
            var a = connect(first);
            a.expectType("HARBOR_SNAPSHOT");
            var b = connect(second);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");
            a.connection.abort();
            Runnable timer = timers.poll(5, TimeUnit.SECONDS);
            assertThat(timer).isNotNull();
            when(clock.instant()).thenReturn(START.plusSeconds(5));
            timer.run();
            assertThat(b.expectType("PLAYER_LEFT").path("playerId").asString()).isEqualTo("42");
            assertThat(get(first, "/api/session").statusCode()).isEqualTo(200);
            post(first, "/logout");
            post(second, "/logout");
            b.expect("closed");
        }
    }

    @Test
    void newLoginDuringGraceGetsFreshEntryAndOldLoginCannotRemoveIt() throws Exception {
        when(profiles.loadUser(any())).thenReturn(new CodyversePrincipal(42, "항구"),
                new CodyversePrincipal(42, "항구"), new CodyversePrincipal(43, "산책자"));
        try (var first = client(); var replacement = client(); var observer = client()) {
            login(first);
            login(replacement);
            login(observer);
            timers.clear();
            var a = connect(first);
            a.expectType("HARBOR_SNAPSHOT");
            var b = connect(observer);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");
            a.connection.abort();
            Runnable timer = timers.poll(5, TimeUnit.SECONDS);
            assertThat(timer).isNotNull();
            var fresh = connect(replacement);
            fresh.expectType("HARBOR_SNAPSHOT");
            b.expectType("PLAYER_LEFT");
            b.expectType("PLAYER_JOINED");
            post(first, "/logout");
            when(clock.instant()).thenReturn(START.plusSeconds(5));
            timer.run();
            fresh.send("{\"type\":\"WAVE\",\"payload\":{}}");
            fresh.expectType("WAVE");
            assertThat(b.expectType("WAVE").path("playerId").asString()).isEqualTo("42");
            post(replacement, "/logout");
            fresh.expect("closed");
            b.expectType("PLAYER_LEFT");
            post(observer, "/logout");
            b.expect("closed");
        }
    }

    @Test
    void chatUsesAuthenticatedIdentityAndServerDistance() throws Exception {
        when(profiles.loadUser(any())).thenReturn(new CodyversePrincipal(42, "항구"),
                new CodyversePrincipal(43, "산책자"), new CodyversePrincipal(44, "동료"));
        try (var first = client(); var second = client(); var third = client()) {
            login(first);
            login(second);
            login(third);
            var a = connect(first);
            a.expectType("HARBOR_SNAPSHOT");
            var b = connect(second);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");
            var c = connect(third);
            c.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");
            b.expectType("PLAYER_JOINED");

            // 첫 시작점 (296, 424)에서 정확히 128px 떨어진 곳까지 허용된 이동만 보낸다.
            double[][] positions = {{336, 424}, {312, 424}, {296, 424}, {296, 400}, {296, 376},
                    {296, 352}, {296, 328}, {296, 304}, {296, 296}};
            long sequence = 0;
            for (double[] position : positions) {
                when(clock.instant()).thenReturn(START.plusMillis(++sequence * 300));
                b.send(move(position[0], position[1], true, sequence));
                a.expectType("PLAYER_MOVED");
                c.expectType("PLAYER_MOVED");
            }
            Instant boundaryTime = START.plusMillis(sequence * 300);
            a.send(new ObjectMapper().writeValueAsString(Map.of("type", "CHAT_SEND", "payload", Map.of(
                    "channel", "BUBBLE", "body", "  안녕하세요 🌊  ", "requestId", "boundary",
                    "playerId", "99", "displayName", "다른 이름", "x", 0, "y", 0))));
            JsonNode echo = a.expectType("CHAT_MESSAGE");
            assertThat(echo.path("playerId").asString()).isEqualTo("42");
            assertThat(echo.path("displayName").asString()).isEqualTo("항구");
            assertThat(echo.path("body").asString()).isEqualTo("안녕하세요 🌊");
            assertThat(echo.path("sentAt").asString()).isEqualTo(boundaryTime.toString());
            assertThat(echo.path("requestId").asString()).isEqualTo("boundary");
            for (Listener recipient : new Listener[]{b, c}) {
                JsonNode received = recipient.expectType("CHAT_MESSAGE");
                assertThat(received.path("channel").asString()).isEqualTo("BUBBLE");
                assertThat(received.path("playerId").asString()).isEqualTo("42");
                assertThat(received.path("body").asString()).isEqualTo(echo.path("body").asString());
                assertThat(received.path("sentAt").asString()).isEqualTo(echo.path("sentAt").asString());
                assertThat(received.has("requestId")).isFalse();
            }

            when(clock.instant()).thenReturn(boundaryTime.plusSeconds(1));
            b.send(move(296, 295, false, ++sequence));
            a.expectType("PLAYER_MOVED");
            c.expectType("PLAYER_MOVED");
            a.send(chat("BUBBLE", "가까운 동료에게", "nearby"));
            assertThat(a.expectType("CHAT_MESSAGE").path("requestId").asString()).isEqualTo("nearby");
            assertThat(c.expectType("CHAT_MESSAGE").path("body").asString()).isEqualTo("가까운 동료에게");

            when(clock.instant()).thenReturn(boundaryTime.plusSeconds(2));
            a.send(chat("GLOBAL", "모두에게", "global"));
            assertThat(a.expectType("CHAT_MESSAGE").path("requestId").asString()).isEqualTo("global");
            for (Listener recipient : new Listener[]{b, c}) {
                JsonNode received = recipient.expectType("CHAT_MESSAGE");
                assertThat(received.path("channel").asString()).isEqualTo("GLOBAL");
                assertThat(received.path("body").asString()).isEqualTo("모두에게");
                assertThat(received.has("requestId")).isFalse();
            }
            post(first, "/logout");
            a.expect("closed");
            b.expectType("PLAYER_LEFT");
            c.expectType("PLAYER_LEFT");
            post(second, "/logout");
            b.expect("closed");
            c.expectType("PLAYER_LEFT");
            post(third, "/logout");
            c.expect("closed");
        }
    }

    @Test
    void chatValidatesInputsAndSharesRateLimitAcrossChannels() throws Exception {
        try (var first = client(); var second = client()) {
            login(first);
            login(second);
            var a = connect(first);
            a.expectType("HARBOR_SNAPSHOT");
            var b = connect(second);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");

            for (String[] invalid : new String[][]{{"UNKNOWN", "hello", "channel"},
                    {"GLOBAL", "\u00a0\uFEFF", "blank"}, {"BUBBLE", "hello\nworld", "newline"},
                    {"GLOBAL", "🌊".repeat(201), "long"}}) {
                a.send(chat(invalid[0], invalid[1], invalid[2]));
                JsonNode error = a.expectType("ERROR");
                assertThat(error.path("code").asString()).isEqualTo("INVALID_MESSAGE");
                assertThat(error.path("requestId").asString()).isEqualTo(invalid[2]);
            }
            a.send(chat("GLOBAL", "hello", " "));
            JsonNode invalidId = a.expectType("ERROR");
            assertThat(invalidId.path("code").asString()).isEqualTo("INVALID_MESSAGE");
            assertThat(invalidId.has("requestId")).isFalse();

            for (int secondIndex = 0; secondIndex < 5; secondIndex++) {
                when(clock.instant()).thenReturn(START.plusSeconds(secondIndex));
                String channel = secondIndex % 2 == 0 ? "GLOBAL" : "BUBBLE";
                String requestId = "accepted-" + secondIndex;
                a.send(chat(channel, "🌊".repeat(200), requestId));
                assertThat(a.expectType("CHAT_MESSAGE").path("requestId").asString()).isEqualTo(requestId);
                assertThat(b.expectType("CHAT_MESSAGE").path("channel").asString()).isEqualTo(channel);
                if (secondIndex == 0) {
                    when(clock.instant()).thenReturn(START.plusMillis(999));
                    a.send(chat("BUBBLE", "too soon", "interval"));
                    assertRateLimit(a, "interval", 1);
                }
            }
            when(clock.instant()).thenReturn(START.plusSeconds(5));
            a.send(chat("BUBBLE", "sixth", "window"));
            assertRateLimit(a, "window", 5000);
            b.send(chat("GLOBAL", "independent", "other"));
            assertThat(b.expectType("CHAT_MESSAGE").path("requestId").asString()).isEqualTo("other");
            assertThat(a.expectType("CHAT_MESSAGE").path("playerId").asString()).isEqualTo("43");

            when(clock.instant()).thenReturn(START.plusSeconds(10));
            a.send(chat("GLOBAL", "after window", "retry"));
            assertThat(a.expectType("CHAT_MESSAGE").path("requestId").asString()).isEqualTo("retry");
            assertThat(b.expectType("CHAT_MESSAGE").path("body").asString()).isEqualTo("after window");
            post(first, "/logout");
            a.expect("closed");
            b.expectType("PLAYER_LEFT");
            post(second, "/logout");
            b.expect("closed");
        }
    }

    @Test
    void chatLimitSurvivesReplacementLeaveAndNewLogin() throws Exception {
        when(profiles.loadUser(any())).thenReturn(new CodyversePrincipal(42, "항구"));
        try (var account = client()) {
            login(account);
            var original = connect(account);
            original.expectType("HARBOR_SNAPSHOT");
            original.send(chat("GLOBAL", "first", "first"));
            original.expectType("CHAT_MESSAGE");

            when(clock.instant()).thenReturn(START.plusMillis(250));
            var replacement = connect(account);
            replacement.expectType("HARBOR_SNAPSHOT");
            original.expectType("SESSION_REPLACED");
            original.expect("closed");
            replacement.send(chat("BUBBLE", "replacement", "replacement"));
            assertRateLimit(replacement, "replacement", 750);
            replacement.send("{\"type\":\"LEAVE\",\"payload\":{}}");
            replacement.expect("closed");

            when(clock.instant()).thenReturn(START.plusMillis(500));
            var returned = connect(account);
            returned.expectType("HARBOR_SNAPSHOT");
            returned.send(chat("GLOBAL", "returned", "returned"));
            assertRateLimit(returned, "returned", 500);
            post(account, "/logout");
            returned.expect("closed");

            login(account);
            var newLogin = connect(account);
            newLogin.expectType("HARBOR_SNAPSHOT");
            newLogin.send(chat("GLOBAL", "new login", "login"));
            assertRateLimit(newLogin, "login", 500);
            when(clock.instant()).thenReturn(START.plusSeconds(1));
            newLogin.send(chat("BUBBLE", "after interval", "success"));
            assertThat(newLogin.expectType("CHAT_MESSAGE").path("requestId").asString()).isEqualTo("success");
            post(account, "/logout");
            newLogin.expect("closed");
        }
    }

    @Test
    void reconnectKeepsRateLimitAndStartsWithNewChatEvents() throws Exception {
        try (var first = client(); var second = client()) {
            login(first);
            login(second);
            timers.clear();
            var a = connect(first);
            a.expectType("HARBOR_SNAPSHOT");
            var b = connect(second);
            b.expectType("HARBOR_SNAPSHOT");
            a.expectType("PLAYER_JOINED");
            a.send(chat("GLOBAL", "before disconnect", "before"));
            a.expectType("CHAT_MESSAGE");
            b.expectType("CHAT_MESSAGE");

            when(clock.instant()).thenReturn(START.plusMillis(500));
            a.connection.abort();
            assertThat(timers.poll(5, TimeUnit.SECONDS)).isNotNull();
            b.send(chat("GLOBAL", "during grace", "grace"));
            assertThat(b.expectType("CHAT_MESSAGE").path("requestId").asString()).isEqualTo("grace");

            var resumed = connect(first);
            resumed.expectType("HARBOR_SNAPSHOT");
            resumed.send(chat("BUBBLE", "resumed", "resumed"));
            assertRateLimit(resumed, "resumed", 500);
            when(clock.instant()).thenReturn(START.plusSeconds(1));
            resumed.send(chat("GLOBAL", "after reconnect", "new"));
            assertThat(resumed.expectType("CHAT_MESSAGE").path("requestId").asString()).isEqualTo("new");
            assertThat(b.expectType("CHAT_MESSAGE").path("body").asString()).isEqualTo("after reconnect");
            post(first, "/logout");
            resumed.expect("closed");
            b.expectType("PLAYER_LEFT");
            post(second, "/logout");
            b.expect("closed");
        }
    }

    private void assertRateLimit(Listener socket, String requestId, long retryAfterMs) throws InterruptedException {
        JsonNode error = socket.expectType("ERROR");
        assertThat(error.path("code").asString()).isEqualTo("CHAT_RATE_LIMITED");
        assertThat(error.path("requestId").asString()).isEqualTo(requestId);
        assertThat(error.path("retryAfterMs").asLong()).isEqualTo(retryAfterMs);
    }

    private String chat(String channel, String body, String requestId) {
        return new ObjectMapper().writeValueAsString(Map.of("type", "CHAT_SEND", "payload", Map.of(
                "channel", channel, "body", body, "requestId", requestId)));
    }

    private String move(double x, double y, boolean moving, long seq) {
        return new ObjectMapper().writeValueAsString(java.util.Map.of("type", "MOVE", "payload", java.util.Map.of(
                "x", x, "y", y, "direction", "UP", "moving", moving, "seq", seq)));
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
        private final StringBuilder text = new StringBuilder();

        @Override
        public CompletionStage<?> onPong(WebSocket socket, ByteBuffer data) {
            events.add("pong");
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                events.add(text.toString());
                text.setLength(0);
            }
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

        JsonNode expectType(String type) throws InterruptedException {
            String event = events.poll(5, TimeUnit.SECONDS);
            assertThat(event).isNotNull();
            JsonNode parsed = new ObjectMapper().readTree(event);
            assertThat(parsed.path("type").asString()).isEqualTo(type);
            return parsed.path("payload");
        }

        void send(String message) throws Exception {
            connection.sendText(message, true).get(5, TimeUnit.SECONDS);
        }
    }
}
