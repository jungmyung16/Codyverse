package com.codyverse.server.auth;

import com.codyverse.server.auth.handler.OAuth2SuccessHandler;
import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.auth.session.LoginSessions;
import com.codyverse.server.avatar.dto.Equipment;
import com.codyverse.server.avatar.dto.Appearance;
import com.codyverse.server.avatar.service.AvatarEquipmentService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.web-origin=https://web.example", "server.servlet.session.cookie.secure=true"})
class SessionApiTest {

    private static final Instant START = Instant.parse("2026-12-01T00:00:00Z");
    private static final String ACTIVITY = "/api/session/activity";

    @MockitoBean
    private Clock clock;
    @MockitoBean
    private AvatarEquipmentService equipment;

    private MockMvc mvc;
    private MockHttpSession session;
    private String header;
    private String token;

    @BeforeEach
    void login(@Autowired WebApplicationContext context, @Autowired FilterChainProxy security,
               @Autowired OAuth2SuccessHandler success, @Autowired ObjectMapper json) throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        when(clock.instant()).thenReturn(START);
        var user = new CodyversePrincipal(42, "항구");
        var auth = UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities());
        session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(auth));
        var request = new MockHttpServletRequest();
        request.setSession(session);
        success.onAuthenticationSuccess(request, new MockHttpServletResponse(), auth);
        var result = mvc.perform(get("/api/csrf").session(session)).andExpect(status().isOk()).andReturn();
        var csrf = json.readTree(result.getResponse().getContentAsByteArray());
        header = csrf.get("headerName").asString();
        token = csrf.get("token").asString();
        assertThat(token).isNotBlank();
    }

    @Test
    void activityValidatedBeforeReloginCannotRenewNewLogin(
            @Autowired WebApplicationContext context, @Autowired FilterChainProxy security,
            @Autowired LoginSessions sessions) throws Exception {
        // 탭 A가 인증과 CSRF 검증을 마친 직후 탭 B에서 같은 세션으로 다시 로그인한다.
        Filter relogin = (request, response, chain) -> {
            when(clock.instant()).thenReturn(START.plusSeconds(60));
            sessions.start(session);
            when(clock.instant()).thenReturn(START.plusSeconds(120));
            chain.doFilter(request, response);
        };
        var delayed = MockMvcBuilders.webAppContextSetup(context).addFilters(security, relogin).build();
        delayed.perform(post(ACTIVITY).session(session).header(header, token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"))
                .andExpect(cookie().doesNotExist("JSESSIONID"));
        mvc.perform(get("/api/session").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresAt").value("2026-12-01T08:01:00Z"));
    }

    @Test
    void harborEntryUsesDefaultSpawnAndEmptyEquipment(@Autowired ObjectMapper json) throws Exception {
        when(equipment.getAppearance(42L)).thenReturn(new Appearance("harbor-spirit", Equipment.EMPTY));
        var map = json.readTree(new ClassPathResource("maps/harbor.json").getContentAsByteArray());
        var spawn = map.get("layers").valueStream()
                .filter(layer -> "spawns".equals(layer.path("name").asString()))
                .flatMap(layer -> layer.get("objects").valueStream())
                .filter(point -> "default".equals(point.path("name").asString()))
                .findFirst().orElseThrow();
        var direction = spawn.get("properties").valueStream()
                .filter(property -> "direction".equals(property.path("name").asString()))
                .findFirst().orElseThrow().get("value").asString();
        mvc.perform(get("/api/harbor/entry").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mapId").value("harbor"))
                .andExpect(jsonPath("$.avatarId").value("harbor-spirit"))
                .andExpect(jsonPath("$.x").value(spawn.get("x").asDouble()))
                .andExpect(jsonPath("$.y").value(spawn.get("y").asDouble()))
                .andExpect(jsonPath("$.direction").value(direction))
                .andExpect(jsonPath("$.equipment.hat").value(nullValue()))
                .andExpect(jsonPath("$.equipment.faceAccessory").value(nullValue()))
                .andExpect(jsonPath("$.equipment.handheld").value(nullValue()))
                .andExpect(cookie().doesNotExist("JSESSIONID"));
    }

    @Test
    void harborEntryRequiresActiveSession() throws Exception {
        mvc.perform(get("/api/harbor/entry"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        when(clock.instant()).thenReturn(START.plus(8, ChronoUnit.HOURS));
        mvc.perform(get("/api/harbor/entry").session(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
    }

    @Test
    void pollingDoesNotExtendIdleDeadline() throws Exception {
        when(clock.instant()).thenReturn(START.plus(7, ChronoUnit.HOURS));
        mvc.perform(get("/api/session").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.playerId").value("42"))
                .andExpect(jsonPath("$.displayName").value("항구"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-01T08:00:00Z"))
                .andExpect(cookie().doesNotExist("JSESSIONID"));
        when(clock.instant()).thenReturn(START.plus(8, ChronoUnit.HOURS));
        mvc.perform(post(ACTIVITY).session(session).header(header, token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void activityRenewsCookieButNeverBeyondFirstLoginPlusOneDay() throws Exception {
        for (int hour : new int[]{7, 14, 21}) {
            when(clock.instant()).thenReturn(START.plus(hour, ChronoUnit.HOURS));
            Instant expected = START.plus(Math.min(hour + 8, 24), ChronoUnit.HOURS);
            mvc.perform(post(ACTIVITY).session(session).header(header, token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.expiresAt").value(expected.toString()))
                    .andExpect(cookie().value("JSESSIONID", session.getId()))
                    .andExpect(cookie().maxAge("JSESSIONID", Math.min(8, 24 - hour) * 3600))
                    .andExpect(cookie().httpOnly("JSESSIONID", true))
                    .andExpect(cookie().secure("JSESSIONID", true))
                    .andExpect(cookie().path("JSESSIONID", "/"))
                    .andExpect(cookie().attribute("JSESSIONID", "SameSite", "Lax"));
            mvc.perform(get("/api/session").session(session))
                    .andExpect(jsonPath("$.expiresAt").value(expected.toString()));
        }
        when(clock.instant()).thenReturn(START.plus(24, ChronoUnit.HOURS));
        mvc.perform(get("/api/session").session(session)).andExpect(status().isUnauthorized());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void invalidCsrfCannotRefreshOrLogout() throws Exception {
        when(clock.instant()).thenReturn(START.plusSeconds(3600));
        mvc.perform(post(ACTIVITY).session(session)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(post("/logout").session(session).header(header, "invalid")).andExpect(status().isForbidden());
        mvc.perform(get("/api/session").session(session))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-01T08:00:00Z"));
        mvc.perform(post("/logout").session(session).header(header, token))
                .andExpect(status().isNoContent()).andExpect(cookie().maxAge("JSESSIONID", 0));
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/session")).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyConfiguredOriginCanSendCredentialedRequests() throws Exception {
        mvc.perform(options(ACTIVITY).header("Origin", "https://web.example")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", header))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://web.example"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
        mvc.perform(get("/api/session").session(session).header("Origin", "https://other.example"))
                .andExpect(status().isForbidden());
    }
}
