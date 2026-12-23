package com.codyverse.server.auth.service;

import com.codyverse.server.auth.client.DiscordGuildClient;
import com.codyverse.server.auth.exception.DiscordAuthenticationException;
import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.user.entity.User;
import com.codyverse.server.user.service.UserService;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class DiscordOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    private final DefaultOAuth2UserService userInfoService;
    private final DiscordGuildClient guildClient;
    private final UserService userService;

    public DiscordOAuth2UserService(DefaultOAuth2UserService userInfoService,
                                    DiscordGuildClient guildClient, UserService userService) {
        this.userInfoService = userInfoService;
        this.guildClient = guildClient;
        this.userService = userService;
    }

    @Override
    public CodyversePrincipal loadUser(OAuth2UserRequest request) {
        if (!"discord".equals(request.getClientRegistration().getRegistrationId())) {
            throw DiscordAuthenticationException.lookupFailed();
        }

        try {
            OAuth2User profile = userInfoService.loadUser(request);
            String discordId = profile.getAttribute("id");
            if (discordId == null || !discordId.matches("[0-9]{1,20}")) {
                throw DiscordAuthenticationException.lookupFailed();
            }

            String token = request.getAccessToken().getTokenValue();
            String nick = guildClient.getCurrentMember(token).nick();
            User user = userService.registerOrUpdate(discordId, displayName(nick, profile));
            return new CodyversePrincipal(user.getId(), user.getDisplayName());
        } catch (DiscordAuthenticationException e) {
            throw e;
        } catch (RuntimeException e) {
            // 외부 응답과 DB 오류의 상세 내용은 로그인 실패 처리기에 전달하지 않는다.
            throw DiscordAuthenticationException.lookupFailed();
        }
    }

    private String displayName(String nick, OAuth2User profile) {
        if (StringUtils.hasText(nick)) {
            return nick;
        }
        String globalName = profile.getAttribute("global_name");
        return StringUtils.hasText(globalName) ? globalName : profile.getAttribute("username");
    }
}
