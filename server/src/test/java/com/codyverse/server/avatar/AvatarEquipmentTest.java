package com.codyverse.server.avatar;

import com.codyverse.server.avatar.dto.Equipment;
import com.codyverse.server.avatar.dto.Appearance;
import com.codyverse.server.avatar.service.AvatarEquipmentService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.local-test-login.enabled=true", "server.address=127.0.0.1",
        "app.web-origin=http://localhost:5173", "app.api-base-url=http://localhost:8080",
        "spring.security.oauth2.client.registration.discord.client-id=test-client",
        "spring.security.oauth2.client.registration.discord.client-secret=test-secret",
        "app.discord.guild-id=1"
})
class AvatarEquipmentTest {

    private static final String ORIGIN = "http://localhost:5173";
    private static final String ITEMS = "/api/avatar/items";
    private static final String EQUIPMENT = "/api/avatar/equipment";
    private static final String APPEARANCE = "/api/avatar/appearance";
    private static final Equipment EMPTY = new Equipment(null, null, null);
    private static final Equipment FIRST = new Equipment("hat_sailor", "face_round_glasses", "hand_lantern");
    private static final Equipment SECOND = new Equipment("hat_beanie", "face_sunglasses", "hand_coffee");

    private final String name = "p4-" + UUID.randomUUID().toString().substring(0, 13);
    private final String otherName = name + "-2";

    @Value("${local.server.port}")
    private int port;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AvatarEquipmentService equipment;

    @AfterEach
    void removeTestUsers() {
        jdbc.update("""
                DELETE FROM avatar_equipment WHERE user_id IN (
                    SELECT id FROM users WHERE discord_user_id IN (?, ?)
                )
                """, "test:" + name, "test:" + otherName);
        jdbc.update("DELETE FROM users WHERE discord_user_id IN (?, ?)", "test:" + name, "test:" + otherName);
    }

    @Test
    void listsItemsAndPersistsEquipmentAcrossLogins() throws Exception {
        try (var first = client(); var other = client()) {
            assertError(get(first, ITEMS), 401, "SESSION_REQUIRED");
            assertError(put(first, json.writeValueAsString(FIRST), false), 401, "SESSION_REQUIRED");
            long playerId = login(first, name);
            long otherId = login(other, otherName);

            var itemResponse = get(first, ITEMS);
            assertThat(itemResponse.statusCode()).isEqualTo(200);
            JsonNode list = json.readTree(itemResponse.body()).get("items");
            assertThat(list.size()).isEqualTo(9);
            Set<String> ids = new HashSet<>();
            for (int i = 0; i < list.size(); i++) {
                JsonNode item = list.get(i);
                ids.add(item.get("id").asString());
                assertThat(item.get("name").asString()).isNotBlank();
                assertThat(item.get("slotType").asString()).isIn("HAT", "FACE_ACCESSORY", "HANDHELD");
            }
            assertThat(ids).containsExactlyInAnyOrder("hat_sailor", "hat_fishing", "hat_beanie", "face_sunglasses",
                    "face_round_glasses", "face_square_glasses", "hand_fishing_rod", "hand_lantern", "hand_coffee");
            assertThat(equipment.getEquipment(playerId)).isEqualTo(EMPTY);

            assertError(put(first, json.writeValueAsString(FIRST), false), 403, "CSRF_INVALID");
            assertSaved(first, FIRST);
            assertThat(equipment.getEquipment(playerId)).isEqualTo(FIRST);
            assertThat(equipment.getEquipment(otherId)).isEqualTo(EMPTY);
            assertError(get(first, "/api/harbor/entry"), 409, "AVATAR_SELECTION_REQUIRED");
            assertThat(equipment.getAppearance(playerId)).isEqualTo(new Appearance(null, FIRST));
            assertAppearanceSaved(first, new Appearance("baby-seal", FIRST));
            assertAppearanceSaved(other, new Appearance("sea-otter", EMPTY));
            var entry = get(first, "/api/harbor/entry");
            assertThat(entry.statusCode()).isEqualTo(200);
            assertThat(json.readTree(entry.body()).path("avatarId").asString()).isEqualTo("baby-seal");
            assertThat(json.readTree(entry.body()).get("equipment"))
                    .isEqualTo(json.readTree(json.writeValueAsString(FIRST)));
            var otherEntry = get(other, "/api/harbor/entry");
            assertThat(otherEntry.statusCode()).isEqualTo(200);
            assertThat(json.readTree(otherEntry.body()).get("equipment"))
                    .isEqualTo(json.readTree(json.writeValueAsString(EMPTY)));

            var partial = new Equipment(null, "face_square_glasses", "hand_coffee");
            assertSaved(first, partial);
            assertThat(rows(playerId)).isEqualTo(2);
            logout(first);
            assertError(put(first, json.writeValueAsString(EMPTY), false), 401, "SESSION_REQUIRED");
            assertThat(login(first, name)).isEqualTo(playerId);
            assertThat(equipment.getAppearance(playerId)).isEqualTo(new Appearance("baby-seal", partial));
            assertSaved(first, EMPTY);
            assertThat(equipment.getEquipment(playerId)).isEqualTo(EMPTY);
            assertThat(rows(playerId)).isZero();
        }
    }

    @Test
    void rejectsInvalidPayloadsAndKeepsAllPreviouslyStoredSlots() throws Exception {
        try (var client = client()) {
            long playerId = login(client, name);
            assertSaved(client, FIRST);
            for (String invalid : new String[]{"", "{", "null", "[]", "{}",
                    "{\"hat\":null,\"faceAccessory\":null}",
                    "{\"hat\":42,\"faceAccessory\":null,\"handheld\":null}",
                    "{\"hat\":null,\"faceAccessory\":{},\"handheld\":null}",
                    "{\"hat\":null,\"faceAccessory\":null,\"handheld\":null,\"playerId\":1}"}) {
                assertError(put(client, invalid, true), 400, "INVALID_REQUEST");
            }
            for (String invalidId : new String[]{"", "missing", "face_sunglasses"}) {
                assertError(put(client, json.writeValueAsString(new Equipment(invalidId, null, "hand_coffee")), true),
                        400, "INVALID_EQUIPMENT");
            }
            assertThat(equipment.getEquipment(playerId)).isEqualTo(FIRST);
            assertThat(rows(playerId)).isEqualTo(3);

            assertThatThrownBy(() -> jdbc.update("""
                    INSERT INTO avatar_equipment (user_id, slot_type, item_id) VALUES (?, 'HAT', 'hat_beanie')
                    """, playerId)).isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.update("""
                    UPDATE avatar_equipment SET item_id = 'hand_coffee' WHERE user_id = ? AND slot_type = 'HAT'
                    """, playerId)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(equipment.getEquipment(playerId)).isEqualTo(FIRST);
        }
    }

    @Test
    void concurrentSavesKeepACompleteAppearanceEvenForNewUsers() throws Exception {
        try (var client = client(); var executor = Executors.newFixedThreadPool(2)) {
            long playerId = login(client, name);
            var firstAppearance = new Appearance("harbor-spirit", FIRST);
            var secondAppearance = new Appearance("baby-seal", SECOND);
            var ready = new CountDownLatch(2);
            var start = new CountDownLatch(1);
            var first = executor.submit(() -> {
                ready.countDown();
                start.await();
                return equipment.saveAppearance(playerId, firstAppearance);
            });
            var second = executor.submit(() -> {
                ready.countDown();
                start.await();
                return equipment.saveAppearance(playerId, secondAppearance);
            });
            boolean bothReady = ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            assertThat(bothReady).isTrue();
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(firstAppearance);
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(secondAppearance);
            assertThat(equipment.getAppearance(playerId)).isIn(firstAppearance, secondAppearance);
            assertThat(rows(playerId)).isEqualTo(3);
        }
    }

    @Test
    void sharesOnlySuccessfulSavesWithConnectedUsers() throws Exception {
        try (var first = client(); var other = client()) {
            long playerId = login(first, name);
            long otherId = login(other, otherName);
            assertAppearanceSaved(first, new Appearance("harbor-spirit", FIRST));
            assertAppearanceSaved(other, new Appearance("sea-otter", EMPTY));
            var a = new Listener();
            var b = new Listener();
            WebSocket socketA = connect(first, a);
            WebSocket socketB = null;
            WebSocket reentered = null;
            try {
                assertEquipment(expectEvent(a, "HARBOR_SNAPSHOT").path("self"), FIRST);
                socketB = connect(other, b);
                JsonNode snapshot = expectEvent(b, "HARBOR_SNAPSHOT");
                assertEquipment(snapshot.path("self"), EMPTY);
                assertThat(snapshot.path("players").size()).isEqualTo(1);
                assertEquipment(snapshot.path("players").get(0), FIRST);
                assertThat(expectEvent(a, "PLAYER_JOINED").path("player").path("playerId").asString())
                        .isEqualTo(Long.toString(otherId));

                assertAppearanceSaved(first, new Appearance("baby-seal", SECOND));
                assertAppearanceEvent(a, playerId, "baby-seal", SECOND);
                assertAppearanceEvent(b, playerId, "baby-seal", SECOND);
                assertThat(equipment.getEquipment(playerId)).isEqualTo(SECOND);
                assertThat(equipment.getEquipment(otherId)).isEqualTo(EMPTY);

                var invalid = new Equipment("missing", null, null);
                assertError(put(first, json.writeValueAsString(invalid), true), 400, "INVALID_EQUIPMENT");
                assertThat(a.messages.poll(200, TimeUnit.MILLISECONDS)).isNull();
                assertThat(b.messages.poll(200, TimeUnit.MILLISECONDS)).isNull();

                socketA.sendText("{\"type\":\"LEAVE\",\"payload\":{}}", true).get(5, TimeUnit.SECONDS);
                assertThat(expectEvent(b, "PLAYER_LEFT").path("playerId").asString())
                        .isEqualTo(Long.toString(playerId));
                var resumed = new Listener();
                reentered = connect(first, resumed);
                JsonNode resumedSelf = expectEvent(resumed, "HARBOR_SNAPSHOT").path("self");
                assertThat(resumedSelf.path("avatarId").asString()).isEqualTo("baby-seal");
                assertEquipment(resumedSelf, SECOND);
                JsonNode joined = expectEvent(b, "PLAYER_JOINED").path("player");
                assertThat(joined.path("avatarId").asString()).isEqualTo("baby-seal");
                assertEquipment(joined, SECOND);

                assertSaved(first, EMPTY);
                assertAppearanceEvent(resumed, playerId, "baby-seal", EMPTY);
                assertAppearanceEvent(b, playerId, "baby-seal", EMPTY);
                logout(first);
                logout(other);
            } finally {
                socketA.abort();
                if (socketB != null) {
                    socketB.abort();
                }
                if (reentered != null) {
                    reentered.abort();
                }
            }
        }
    }

    @Test
    void requiresInitialSelectionAndRejectsPartialAppearanceChanges() throws Exception {
        try (var client = client()) {
            assertError(get(client, APPEARANCE), 401, "SESSION_REQUIRED");
            long playerId = login(client, name);
            var initial = json.readTree(get(client, APPEARANCE).body());
            assertThat(initial.path("avatarId").isNull()).isTrue();
            assertEquipment(initial, EMPTY);
            var listener = new Listener();
            var socket = client.newWebSocketBuilder().header("Origin", ORIGIN)
                    .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/harbor"), listener).get(5, TimeUnit.SECONDS);
            try {
                assertThat(expectEvent(listener, "ERROR").path("code").asString()).isEqualTo("AVATAR_SELECTION_REQUIRED");
            } finally {
                socket.abort();
            }
            var selected = new Appearance("harbor-spirit", FIRST);
            assertError(putAppearance(client, selected, false), 403, "CSRF_INVALID");
            assertAppearanceSaved(client, selected);
            assertError(putAppearance(client, new Appearance("missing", SECOND), true), 400, "INVALID_AVATAR");
            assertError(putAppearance(client, new Appearance(null, SECOND), true), 400, "INVALID_AVATAR");
            assertError(putAppearance(client, new Appearance("sea-otter", new Equipment("missing", null, null)), true), 400, "INVALID_EQUIPMENT");
            assertThat(equipment.getAppearance(playerId)).isEqualTo(selected);
            assertAppearanceSaved(client, new Appearance("sea-otter", FIRST));
            assertThat(equipment.getAppearance(playerId)).isEqualTo(new Appearance("sea-otter", FIRST));
        }
    }

    private long rows(long playerId) {
        return jdbc.queryForObject("SELECT count(*) FROM avatar_equipment WHERE user_id = ?", Long.class, playerId);
    }

    private HttpClient client() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    private URI http(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return send(client, HttpRequest.newBuilder(http(path)).build());
    }

    private HttpResponse<String> send(HttpClient client, HttpRequest request) throws Exception {
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private long login(HttpClient client, String testUser) throws Exception {
        var response = send(client, HttpRequest.newBuilder(http("/api/dev/login"))
                .header("Origin", ORIGIN).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("testUser", testUser))))
                .build());
        assertThat(response.statusCode()).isEqualTo(200);
        return Long.parseLong(json.readTree(response.body()).get("playerId").asString());
    }

    private void logout(HttpClient client) throws Exception {
        var request = HttpRequest.newBuilder(http("/logout")).POST(HttpRequest.BodyPublishers.noBody());
        addCsrf(client, request);
        assertThat(send(client, request.build()).statusCode()).isEqualTo(204);
    }

    private HttpResponse<String> put(HttpClient client, String body, boolean csrf) throws Exception {
        var request = HttpRequest.newBuilder(http(EQUIPMENT)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body));
        if (csrf) {
            addCsrf(client, request);
        }
        return send(client, request.build());
    }

    private HttpResponse<String> putAppearance(HttpClient client, Appearance requested, boolean csrf) throws Exception {
        var request = HttpRequest.newBuilder(http(APPEARANCE)).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(requested)));
        if (csrf) addCsrf(client, request);
        return send(client, request.build());
    }

    private void assertAppearanceSaved(HttpClient client, Appearance requested) throws Exception {
        var response = putAppearance(client, requested, true);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body())).isEqualTo(json.readTree(json.writeValueAsString(requested)));
    }

    private void addCsrf(HttpClient client, HttpRequest.Builder request) throws Exception {
        var response = get(client, "/api/csrf");
        assertThat(response.statusCode()).isEqualTo(200);
        var csrf = json.readTree(response.body());
        request.header(csrf.get("headerName").asString(), csrf.get("token").asString());
    }

    private void assertSaved(HttpClient client, Equipment requested) throws Exception {
        var response = put(client, json.writeValueAsString(requested), true);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body())).isEqualTo(json.readTree(json.writeValueAsString(requested)));
        assertThat(json.readTree(response.body()).size()).isEqualTo(3);
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(json.readTree(response.body()).get("code").asString()).isEqualTo(code);
    }

    private WebSocket connect(HttpClient client, Listener listener) throws Exception {
        WebSocket socket = client.newWebSocketBuilder().header("Origin", ORIGIN)
                .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/harbor"), listener).get(5, TimeUnit.SECONDS);
        try {
            socket.sendPing(ByteBuffer.wrap(new byte[]{1})).get(5, TimeUnit.SECONDS);
            assertThat(listener.pongs.poll(5, TimeUnit.SECONDS)).isNotNull();
            return socket;
        } catch (Exception | AssertionError ex) {
            socket.abort();
            throw ex;
        }
    }

    private void assertAppearanceEvent(Listener listener, long playerId, String avatarId, Equipment expected) throws Exception {
        JsonNode payload = expectEvent(listener, "EQUIPMENT_CHANGED");
        assertThat(payload.get("playerId").asString()).isEqualTo(Long.toString(playerId));
        assertThat(payload.path("avatarId").asString()).isEqualTo(avatarId);
        assertEquipment(payload, expected);
    }

    private void assertEquipment(JsonNode player, Equipment expected) {
        assertThat(player.get("equipment")).isEqualTo(json.readTree(json.writeValueAsString(expected)));
    }

    private JsonNode expectEvent(Listener listener, String type) throws Exception {
        String message = listener.messages.poll(5, TimeUnit.SECONDS);
        assertThat(message).isNotNull();
        JsonNode event = json.readTree(message);
        assertThat(event.get("type").asString()).isEqualTo(type);
        return event.get("payload");
    }

    private static class Listener implements WebSocket.Listener {

        private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final BlockingQueue<Boolean> pongs = new LinkedBlockingQueue<>();
        private final StringBuilder text = new StringBuilder();

        @Override
        public void onOpen(WebSocket socket) {
            socket.request(1);
        }

        @Override
        public CompletionStage<?> onPong(WebSocket socket, ByteBuffer data) {
            pongs.add(true);
            socket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                messages.add(text.toString());
                text.setLength(0);
            }
            socket.request(1);
            return null;
        }
    }
}
