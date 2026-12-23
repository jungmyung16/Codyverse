package com.codyverse.server.auth;

import com.codyverse.server.auth.session.LocalTestLoginController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.web-origin=http://localhost:5173", "app.api-base-url=http://localhost:8080",
        "spring.security.oauth2.client.registration.discord.client-id=test-client",
        "spring.security.oauth2.client.registration.discord.client-secret=test-secret",
        "app.discord.guild-id=1"
})
abstract class DisabledLocalTestLoginSupport {

    @Test
    void hasNoDevelopmentLoginOrSecurityException(@Autowired WebApplicationContext context,
                                                 @Autowired FilterChainProxy security) throws Exception {
        assertThat(context.getBeansOfType(LocalTestLoginController.class)).isEmpty();
        var mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        mvc.perform(post("/api/dev/login").header("Origin", "http://localhost:5173")
                        .contentType("application/json").content("{\"testUser\":\"player-1\"}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
    }
}

@ActiveProfiles("local")
@TestPropertySource(properties = "app.local-test-login.enabled=false")
class DisabledLocalTestLoginTest extends DisabledLocalTestLoginSupport {}

@ActiveProfiles({"local", "prod"})
@TestPropertySource(properties = "app.local-test-login.enabled=true")
class ProductionLocalTestLoginTest extends DisabledLocalTestLoginSupport {}
