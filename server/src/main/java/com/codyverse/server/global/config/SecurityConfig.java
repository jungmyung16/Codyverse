package com.codyverse.server.global.config;

import com.codyverse.server.auth.handler.OAuth2FailureHandler;
import com.codyverse.server.auth.handler.OAuth2SuccessHandler;
import com.codyverse.server.auth.service.DiscordOAuth2UserService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    DefaultOAuth2UserService discordUserInfoService() {
        return new DefaultOAuth2UserService();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, DiscordOAuth2UserService discordUserService,
                                            OAuth2SuccessHandler successHandler,
                                            OAuth2FailureHandler failureHandler) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/oauth2/authorization/discord", "/login/oauth2/code/discord").permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(login -> login
                        .userInfoEndpoint(info -> info.userService(discordUserService))
                        .successHandler(successHandler)
                        .failureHandler(failureHandler))
                .build();
    }
}
