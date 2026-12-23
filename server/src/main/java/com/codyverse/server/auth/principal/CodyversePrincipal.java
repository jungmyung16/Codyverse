package com.codyverse.server.auth.principal;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

public record CodyversePrincipal(long playerId, String displayName) implements OAuth2User, Serializable {

    @Override
    public String getName() {
        return Long.toString(playerId);
    }

    @Override
    public Map<String, Object> getAttributes() {
        return Map.of("playerId", getName(), "displayName", displayName);
    }

    @Override
    public List<GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }
}
