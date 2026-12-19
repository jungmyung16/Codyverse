package com.codyverse.server.global.config;

import com.codyverse.server.auth.handler.OAuth2FailureHandler;
import com.codyverse.server.auth.handler.OAuth2SuccessHandler;
import com.codyverse.server.auth.service.DiscordOAuth2UserService;
import com.codyverse.server.auth.session.LoginSessions;
import com.codyverse.server.global.exception.BusinessException;
import com.codyverse.server.global.exception.ErrorCode;
import com.codyverse.server.global.response.ErrorResponse;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ThreadPoolTaskScheduler sessionScheduler(Clock clock) {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("session-expiry-");
        scheduler.setClock(clock);
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }

    @Bean
    DefaultOAuth2UserService discordUserInfoService() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        var factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(5));
        var rest = new RestTemplate(factory);
        rest.setErrorHandler(new OAuth2ErrorResponseErrorHandler());
        var service = new DefaultOAuth2UserService();
        service.setRestOperations(rest);
        return service;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, DiscordOAuth2UserService discordUserService,
                                            OAuth2SuccessHandler successHandler,
                                            OAuth2FailureHandler failureHandler, LoginSessions sessions,
                                            ObjectMapper json, @Value("${app.web-origin}") String origin) throws Exception {
        return http
                .cors(cors -> cors.configurationSource(corsSource(origin)))
                .requestCache(cache -> cache.disable())
                .addFilterBefore(sessionGuard(sessions, json), CsrfFilter.class)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((req, res, ex) -> writeError(res, json, ErrorCode.SESSION_REQUIRED))
                        .accessDeniedHandler((req, res, ex) -> writeError(res, json,
                                ex instanceof CsrfException ? ErrorCode.CSRF_INVALID : ErrorCode.FORBIDDEN)))
                .logout(logout -> logout.logoutUrl("/logout").deleteCookies("JSESSIONID")
                        .invalidateHttpSession(false)
                        .addLogoutHandler((req, res, auth) -> sessions.invalidate(req.getSession(false)))
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/oauth2/authorization/discord", "/login/oauth2/code/discord").permitAll()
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

    private Filter sessionGuard(LoginSessions sessions, ObjectMapper json) {
        return (request, response, chain) -> {
            HttpServletRequest http = (HttpServletRequest) request;
            String path = http.getRequestURI().substring(http.getContextPath().length());
            if (!path.equals("/oauth2/authorization/discord") && !path.equals("/login/oauth2/code/discord")) {
                try {
                    sessions.expiresAt(http.getSession(false));
                } catch (BusinessException ex) {
                    writeError((HttpServletResponse) response, json, ex.getErrorCode());
                    return;
                }
            }
            chain.doFilter(request, response);
        };
    }

    private void writeError(HttpServletResponse response, ObjectMapper json, ErrorCode code) throws IOException {
        response.setStatus(code.getStatus().value());
        response.setContentType("application/json");
        json.writeValue(response.getOutputStream(), ErrorResponse.from(code));
    }
}
