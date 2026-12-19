package com.codyverse.server.auth;

import com.codyverse.server.auth.exception.DiscordAuthenticationException;
import com.codyverse.server.auth.handler.OAuth2FailureHandler;
import com.codyverse.server.auth.handler.OAuth2SuccessHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.web-origin=http://localhost:5173",
        "app.api-base-url=http://localhost:8081",
        "spring.security.oauth2.client.registration.discord.client-id=12345",
        "spring.security.oauth2.client.registration.discord.client-secret=test-secret"
})
class OAuth2LoginTest {

    @Autowired
    private OAuth2SuccessHandler success;

    @Autowired
    private OAuth2FailureHandler failure;

    private MockMvc mvc;

    @BeforeEach
    void setUp(@Autowired WebApplicationContext context, @Autowired FilterChainProxy security) {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }

    @Test
    void startsDiscordLoginWithoutLeakingSecret() throws Exception {
        String url = mvc.perform(get("/oauth2/authorization/discord"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(url).startsWith("https://discord.com/oauth2/authorize?")
                .contains("response_type=code", "client_id=12345", "state=", "identify", "guilds.members.read")
                .doesNotContain("test-secret", "access_token", "JSESSIONID");
    }

    @Test
    void anonymousRequestCannotReadProtectedResource() throws Exception {
        int code = mvc.perform(get("/api/session")).andReturn().getResponse().getStatus();
        assertThat(code).isIn(302, 401, 403);
    }

    @Test
    void rejectsCallbackWithoutAuthorizationRequest() throws Exception {
        String url = mvc.perform(get("/login/oauth2/code/discord").param("state", "invalid").param("code", "fake"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(url).isEqualTo("http://localhost:5173/?auth=failed");
    }

    @Test
    void successRedirectIgnoresUntrustedParameters() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("redirect_uri", "https://example.invalid/");
        request.setParameter("access_token", "test-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        success.onAuthenticationSuccess(request, response, mock(Authentication.class));
        assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:5173/?auth=ok");
    }

    @Test
    void distinguishesNonMemberFromLookupFailureAndInvalidatesOldSession() throws Exception {
        checkFailure(DiscordAuthenticationException.notMember(), "not-member", true);
        checkFailure(DiscordAuthenticationException.lookupFailed(), "failed", true);
        checkFailure(new OAuth2AuthenticationException("access_denied"), "failed", false);
    }

    private void checkFailure(OAuth2AuthenticationException error, String expected, boolean invalidate)
            throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();
        failure.onAuthenticationFailure(request, response, error);
        assertThat(response.getRedirectedUrl()).isEqualTo("http://localhost:5173/?auth=" + expected);
        assertThat(session.isInvalid()).isEqualTo(invalidate);
    }
}
