package com.codyverse.server.avatar.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record Appearance(String avatarId, Equipment equipment) {}
