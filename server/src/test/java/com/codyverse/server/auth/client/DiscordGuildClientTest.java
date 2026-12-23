package com.codyverse.server.auth.client;

import com.codyverse.server.auth.exception.DiscordAuthenticationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DiscordGuildClientTest {

    private final DiscordGuildClient guild = new DiscordGuildClient(new JsonMapper(), "123");
    private final HttpClient http = mock(HttpClient.class);

    @BeforeEach
    void replaceTransport() {
        ReflectionTestUtils.setField(guild, "client", http);
    }

    @SuppressWarnings("unchecked")
    private void respond(int status, String body) throws Exception {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        doAnswer(call -> {
            HttpRequest request = call.getArgument(0);
            assertThat(request.uri().toString()).isEqualTo("https://discord.com/api/v10/users/@me/guilds/123/member");
            assertThat(request.headers().firstValue("Authorization")).contains("Bearer test-token");
            return CompletableFuture.completedFuture(response);
        }).when(http).sendAsync(any(HttpRequest.class), any());
    }

    @Test
    void readsNicknameAndAcceptsMemberWithoutNickname() throws Exception {
        respond(200, "{\"roles\":[],\"nick\":\"광장\"}");
        assertThat(guild.getCurrentMember("test-token").nick()).isEqualTo("광장");
        respond(200, "{\"roles\":[]}");
        assertThat(guild.getCurrentMember("test-token").nick()).isNull();
    }

    private DiscordAuthenticationException failure() {
        return assertThrows(DiscordAuthenticationException.class, () -> guild.getCurrentMember("test-token"));
    }

    @Test
    void onlyUnknownMemberMeansNotMember() throws Exception {
        respond(404, "{\"code\":10007}");
        assertThat(failure().isNotMember()).isTrue();
        respond(404, "{\"code\":10004}");
        assertThat(failure().isNotMember()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 429, 500, 503})
    void treatsUpstreamErrorsAsLookupFailures(int status) throws Exception {
        respond(status, "{\"code\":10007}");
        assertThat(failure().isNotMember()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "invalid", "{}", "{\"roles\":[],\"nick\":42}"})
    void rejectsMalformedSuccess(String body) throws Exception {
        respond(200, body);
        assertThat(failure().isNotMember()).isFalse();
    }

    @Test
    void hidesTransportDetailsOnTimeout() throws Exception {
        when(http.sendAsync(any(HttpRequest.class), any()))
                .thenReturn(CompletableFuture.failedFuture(new HttpTimeoutException("test-token")));
        DiscordAuthenticationException error = failure();
        assertThat(error.isNotMember()).isFalse();
        assertThat(error).hasNoCause().hasMessageNotContaining("test-token");
    }
}
