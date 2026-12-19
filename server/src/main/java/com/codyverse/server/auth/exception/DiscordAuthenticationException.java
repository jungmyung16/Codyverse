package com.codyverse.server.auth.exception;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

public final class DiscordAuthenticationException extends OAuth2AuthenticationException {

    private static final String NOT_MEMBER = "discord_not_member";
    private static final String LOOKUP_FAILED = "discord_member_lookup_failed";

    private DiscordAuthenticationException(String code) {
        super(new OAuth2Error(code), code);
    }

    public static DiscordAuthenticationException notMember() {
        return new DiscordAuthenticationException(NOT_MEMBER);
    }

    public static DiscordAuthenticationException lookupFailed() {
        return new DiscordAuthenticationException(LOOKUP_FAILED);
    }

    public boolean isNotMember() {
        return NOT_MEMBER.equals(getError().getErrorCode());
    }
}
