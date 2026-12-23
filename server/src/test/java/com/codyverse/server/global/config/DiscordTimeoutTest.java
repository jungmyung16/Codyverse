package com.codyverse.server.global.config;

import com.codyverse.server.auth.client.DiscordGuildClient;
import com.codyverse.server.auth.exception.DiscordAuthenticationException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DiscordTimeoutTest {

    private final CountDownLatch releaseBody = new CountDownLatch(1);
    private final CountDownLatch bodyStarted = new CountDownLatch(1);
    private HttpServer server;
    private URI endpoint;

    @BeforeEach
    void startSlowResponse() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write('{');
                exchange.getResponseBody().flush();
                bodyStarted.countDown();
                releaseBody.await(12, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        releaseBody.countDown();
        server.stop(0);
    }

    @Test
    void memberLookupStopsWhileBodyIsPending() {
        var guild = new DiscordGuildClient(new JsonMapper(), "123");
        ReflectionTestUtils.setField(guild, "memberUri", endpoint);
        long start = System.nanoTime();
        var failure = assertThrows(DiscordAuthenticationException.class,
                () -> guild.getCurrentMember("test-token"));
        assertThat(failure.isNotMember()).isFalse();
        assertBodyTimeout(start);
    }

    @Test
    void userInfoStopsWhileBodyIsPending() {
        var service = new OAuth2ClientConfig().discordUserInfoService();
        var registration = ClientRegistration.withRegistrationId("discord")
                .clientId("test").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/callback")
                .authorizationUri(endpoint.toString()).tokenUri(endpoint.toString())
                .userInfoUri(endpoint.toString()).userNameAttributeName("id").build();
        var token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "test-token", null, null);
        var request = new OAuth2UserRequest(registration, token);
        long start = System.nanoTime();
        assertThrows(OAuth2AuthenticationException.class, () -> service.loadUser(request));
        assertBodyTimeout(start);
    }

    private void assertBodyTimeout(long start) {
        assertThat(bodyStarted.getCount()).isZero();
        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .isBetween(Duration.ofSeconds(4), Duration.ofSeconds(8));
    }
}
