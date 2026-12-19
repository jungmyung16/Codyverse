package com.codyverse.server.auth.service;

import com.codyverse.server.auth.client.DiscordGuildClient;
import com.codyverse.server.auth.dto.DiscordGuildMemberResponse;
import com.codyverse.server.auth.exception.DiscordAuthenticationException;
import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.user.entity.User;
import com.codyverse.server.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.user.OAuth2User;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class DiscordOAuth2UserServiceTest {

    private final DefaultOAuth2UserService profiles = mock(DefaultOAuth2UserService.class);
    private final DiscordGuildClient guild = mock(DiscordGuildClient.class);
    private final UserService users = mock(UserService.class);
    private final DiscordOAuth2UserService service = new DiscordOAuth2UserService(profiles, guild, users);
    private final OAuth2UserRequest request = mock(OAuth2UserRequest.class);
    private final OAuth2User profile = mock(OAuth2User.class);

    @BeforeEach
    void setUpDiscordLogin() {
        ClientRegistration registration = mock(ClientRegistration.class);
        when(registration.getRegistrationId()).thenReturn("discord");
        when(request.getClientRegistration()).thenReturn(registration);
        OAuth2AccessToken token = mock(OAuth2AccessToken.class);
        when(token.getTokenValue()).thenReturn("test-token");
        when(request.getAccessToken()).thenReturn(token);
        when(profiles.loadUser(request)).thenReturn(profile);
        when(profile.getAttribute("id")).thenReturn("123");
        when(profile.getAttribute("username")).thenReturn("harbor");
    }

    @ParameterizedTest
    @CsvSource({"부두,등대,부두", ",등대,등대", "'  ',등대,등대", ",,harbor"})
    void usesNamePriorityAndExposesOnlyGameIdentity(String nick, String globalName, String expected) {
        when(profile.getAttribute("global_name")).thenReturn(globalName);
        when(guild.getCurrentMember("test-token")).thenReturn(new DiscordGuildMemberResponse(nick));
        User user = mock(User.class);
        when(user.getId()).thenReturn(7L);
        when(user.getDisplayName()).thenReturn(expected);
        when(users.registerOrUpdate("123", expected)).thenReturn(user);

        CodyversePrincipal principal = service.loadUser(request);

        assertThat(principal.getName()).isEqualTo("7");
        assertThat(principal.getAttributes()).hasSize(2)
                .containsEntry("playerId", "7").containsEntry("displayName", expected);
    }

    @Test
    void checksMembershipAgainBeforeWritingUser() {
        when(guild.getCurrentMember("test-token"))
                .thenThrow(DiscordAuthenticationException.notMember())
                .thenThrow(DiscordAuthenticationException.lookupFailed());
        assertThat(assertThrows(DiscordAuthenticationException.class, () -> service.loadUser(request))
                .isNotMember()).isTrue();
        assertThat(assertThrows(DiscordAuthenticationException.class, () -> service.loadUser(request))
                .isNotMember()).isFalse();
        verifyNoInteractions(users);
    }

    @Test
    void refusesLoginWhenPersistenceFails() {
        when(guild.getCurrentMember("test-token")).thenReturn(new DiscordGuildMemberResponse("부두"));
        when(users.registerOrUpdate("123", "부두")).thenThrow(new DataIntegrityViolationException("private"));
        DiscordAuthenticationException error = assertThrows(DiscordAuthenticationException.class,
                () -> service.loadUser(request));
        assertThat(error.isNotMember()).isFalse();
        assertThat(error).hasNoCause().hasMessageNotContaining("private");
    }
}
