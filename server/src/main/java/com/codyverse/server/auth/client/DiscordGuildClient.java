package com.codyverse.server.auth.client;

import com.codyverse.server.auth.dto.DiscordGuildMemberResponse;
import com.codyverse.server.auth.exception.DiscordAuthenticationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
public class DiscordGuildClient {

    private static final int UNKNOWN_MEMBER = 10007;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final ObjectMapper objectMapper;
    private final URI memberUri;

    public DiscordGuildClient(ObjectMapper objectMapper, @Value("${app.discord.guild-id}") String guildId) {
        if (!guildId.matches("[0-9]{1,20}")) {
            throw new IllegalArgumentException("디스코드 서버 ID는 숫자여야 합니다.");
        }
        this.objectMapper = objectMapper;
        this.memberUri = URI.create("https://discord.com/api/v10/users/@me/guilds/" + guildId + "/member");
    }

    public DiscordGuildMemberResponse getCurrentMember(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            throw DiscordAuthenticationException.lookupFailed();
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(memberUri)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            // Java 25의 요청 제한은 헤더 수신까지만 적용되므로 본문 완료까지 별도로 제한한다.
            var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
            HttpResponse<byte[]> response;
            try {
                response = pending.get(REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException | InterruptedException e) {
                pending.cancel(true);
                throw e;
            }
            return parseResponse(response.statusCode(), response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw DiscordAuthenticationException.lookupFailed();
        } catch (ExecutionException | CancellationException | TimeoutException | JacksonException | IllegalArgumentException e) {
            // 헤더나 응답 본문이 포함될 수 있는 원본 예외는 인증 오류에 전달하지 않는다.
            throw DiscordAuthenticationException.lookupFailed();
        }
    }

    private DiscordGuildMemberResponse parseResponse(int status, byte[] body) {
        if (status != 200 && status != 404) {
            throw DiscordAuthenticationException.lookupFailed();
        }
        JsonNode member = objectMapper.readTree(body);
        if (member == null || !member.isObject()) {
            throw DiscordAuthenticationException.lookupFailed();
        }
        if (status == 404) {
            JsonNode code = member.path("code");
            if (code.isInt() && code.intValue() == UNKNOWN_MEMBER) {
                throw DiscordAuthenticationException.notMember();
            }
            throw DiscordAuthenticationException.lookupFailed();
        }

        JsonNode nick = member.get("nick");
        if (!member.path("roles").isArray() || (nick != null && !nick.isNull() && !nick.isString())) {
            throw DiscordAuthenticationException.lookupFailed();
        }
        return new DiscordGuildMemberResponse(nick == null || nick.isNull() ? null : nick.asString());
    }
}
