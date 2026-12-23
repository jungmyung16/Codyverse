package com.codyverse.server.avatar.dto;

import com.codyverse.server.avatar.entity.SlotType;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.ALWAYS)
public record Equipment(String hat, String faceAccessory, String handheld) {

    public static final Equipment EMPTY = new Equipment(null, null, null);

    public String itemId(SlotType slotType) {
        return switch (slotType) {
            case HAT -> hat;
            case FACE_ACCESSORY -> faceAccessory;
            case HANDHELD -> handheld;
        };
    }
}
