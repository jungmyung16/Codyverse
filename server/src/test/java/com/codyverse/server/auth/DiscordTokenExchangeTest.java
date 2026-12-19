package com.codyverse.server.auth;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.auth.service.DiscordOAuth2UserService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.web-origin=http://localhost:5173",
        "app.api-base-url=http://localhost:8081",
        "spring.security.oauth2.client.registration.discord.client-id=test-client",
        "spring.security.oauth2.client.registration.discord.client-secret=private-test-secret"
})
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class DiscordTokenExchangeTest {

    private static final String CONTEXT = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
    private static HttpServer server;
    private MockMvc mvc;
    private MockHttpSession session;

    @MockitoBean
    private DiscordOAuth2UserService profiles;

    @DynamicPropertySource
    static void tokenEndpoint(DynamicPropertyRegistry properties) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        properties.add("spring.security.oauth2.client.provider.discord.token-uri",
                () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/token");
    }

    @AfterAll
    static void shutdown() {
        server.stop(0);
    }

    @BeforeEach
    void setup(@Autowired WebApplicationContext context, @Autowired FilterChainProxy security) {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        session = new MockHttpSession();
    }

    private void login(String result) throws Exception {
        String url = mvc.perform(get("/oauth2/authorization/discord").session(session))
                .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        String state = UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("state");
        mvc.perform(get("/login/oauth2/code/discord").session(session)
                .param("state", UriUtils.decode(state, StandardCharsets.UTF_8)).param("code", "private-test-code"))
                .andExpect(redirectedUrl("http://localhost:5173/?auth=" + result));
    }

    @Test
    void exchangesCodeAndAuthenticates(CapturedOutput output) throws Exception {
        when(profiles.loadUser(any())).thenReturn(new CodyversePrincipal(42, "항구"));
        var endpoint = server.createContext("/token", exchange -> {
            try (exchange) {
                String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                boolean valid = exchange.getRequestMethod().equals("POST")
                        && form.contains("grant_type=authorization_code") && form.contains("code=private-test-code")
                        && exchange.getRequestHeaders().containsKey("Authorization");
                respond(exchange, valid ? 200 : 400, """
                        {"access_token":"private-test-token","token_type":"Bearer","expires_in":3600}
                        """);
            }
        });
        try {
            login("ok");
            verify(profiles).loadUser(argThat(r -> r.getAccessToken().getTokenValue().equals("private-test-token")));
            assertThat(session.getAttribute(CONTEXT)).isNotNull();
            assertNoSecrets(output);
        } finally {
            server.removeContext(endpoint);
        }
    }

    @Test
    void rejectsRedirectWithoutForwardingTokenRequest(CapturedOutput output) throws Exception {
        var tokenRequests = new AtomicInteger();
        var redirectedRequests = new AtomicInteger();
        var target = server.createContext("/unexpected", exchange -> {
            try (exchange) {
                redirectedRequests.incrementAndGet();
                respond(exchange, 400, "{}");
            }
        });
        var endpoint = server.createContext("/token", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                tokenRequests.incrementAndGet();
                exchange.getResponseHeaders().set("Location", "/unexpected");
                respond(exchange, 307, """
                        {"access_token":"private-test-token","token_type":"Bearer","expires_in":3600}
                        """);
            }
        });
        try {
            login("failed");
            assertThat(tokenRequests.get()).isEqualTo(1);
            assertThat(redirectedRequests.get()).isZero();
            verifyNoInteractions(profiles);
            assertThat(session.getAttribute(CONTEXT)).isNull();
            assertNoSecrets(output);
        } finally {
            server.removeContext(endpoint);
            server.removeContext(target);
        }
    }

    enum Failure { SLOW_HEADERS, SLOW_BODY, OAUTH_ERROR, UNAVAILABLE, MALFORMED }

    @ParameterizedTest
    @EnumSource(Failure.class)
    void rejectsFailedExchange(Failure failure, CapturedOutput output) throws Exception {
        var release = new CountDownLatch(1);
        var reached = new CountDownLatch(1);
        var endpoint = server.createContext("/token", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                if (failure == Failure.SLOW_BODY) {
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, 0);
                    exchange.getResponseBody().write('{');
                    exchange.getResponseBody().flush();
                }
                reached.countDown();
                switch (failure) {
                    case SLOW_HEADERS, SLOW_BODY -> release.await(10, TimeUnit.SECONDS);
                    case MALFORMED -> respond(exchange, 200, "private-test-token");
                    case OAUTH_ERROR, UNAVAILABLE -> respond(exchange, failure == Failure.OAUTH_ERROR ? 400 : 503, """
                            {"error":"invalid_grant","error_description":"private-test-code private-test-secret"}
                            """);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            long start = System.nanoTime();
            login("failed");
            assertThat(reached.getCount()).isZero();
            if (failure == Failure.SLOW_BODY || failure == Failure.SLOW_HEADERS) {
                assertThat(Duration.ofNanos(System.nanoTime() - start))
                        .isBetween(Duration.ofSeconds(4), Duration.ofSeconds(8));
            }
            verifyNoInteractions(profiles);
            assertThat(session.getAttribute(CONTEXT)).isNull();
            assertNoSecrets(output);
        } finally {
            release.countDown();
            server.removeContext(endpoint);
        }
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static void assertNoSecrets(CapturedOutput output) {
        assertThat(output.getAll()).doesNotContain("private-test-code", "private-test-token", "private-test-secret");
    }
}
