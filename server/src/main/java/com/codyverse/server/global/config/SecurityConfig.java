package com.codyverse.server.global.config;

import com.codyverse.server.auth.handler.OAuth2FailureHandler;
import com.codyverse.server.auth.handler.OAuth2SuccessHandler;
import com.codyverse.server.auth.service.DiscordOAuth2UserService;
import com.codyverse.server.auth.session.LocalTestLoginController;
import com.codyverse.server.auth.session.LoginSessions;
import com.codyverse.server.global.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, DiscordOAuth2UserService discordUserService,
                                            OAuth2SuccessHandler successHandler,
                                            OAuth2FailureHandler failureHandler, LoginSessions sessions,
                                            ObjectMapper json, @Value("${app.web-origin}") String origin,
                                            ObjectProvider<LocalTestLoginController> localLogin) throws Exception {
        var writer = new SecurityErrorResponseWriter(json);
        boolean localLoginEnabled = localLogin.getIfAvailable() != null;
        RequestMatcher localLoginRequest = request -> localLoginEnabled
                && "POST".equals(request.getMethod())
                && request.getRequestURI().equals(request.getContextPath() + LocalTestLoginController.PATH);
        return http
                .cors(cors -> cors.configurationSource(corsSource(origin)))
                .requestCache(cache -> cache.disable())
                .csrf(csrf -> csrf.ignoringRequestMatchers(localLoginRequest))
                .addFilterBefore(new SessionGuardFilter(sessions, writer, localLoginRequest), CsrfFilter.class)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((req, res, ex) -> writer.write(res, ErrorCode.SESSION_REQUIRED))
                        .accessDeniedHandler((req, res, ex) -> writer.write(res,
                                ex instanceof CsrfException ? ErrorCode.CSRF_INVALID : ErrorCode.FORBIDDEN)))
                .logout(logout -> logout.logoutUrl("/logout").deleteCookies("JSESSIONID")
                        .invalidateHttpSession(false)
                        .addLogoutHandler((req, res, auth) -> sessions.invalidate(req.getSession(false)))
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(SessionGuardFilter.LOGIN, SessionGuardFilter.CALLBACK).permitAll()
                        .requestMatchers(localLoginRequest).permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(login -> login
                        .userInfoEndpoint(info -> info.userService(discordUserService))
                        .successHandler(successHandler)
                        .failureHandler(failureHandler))
                .build();
    }

    private UrlBasedCorsConfigurationSource corsSource(String origin) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(origin));
        cors.setAllowCredentials(true);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Content-Type", "X-CSRF-TOKEN"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        source.registerCorsConfiguration("/logout", cors);
        return source;
    }
}
