package com.codyverse.server.avatar.dto;

import com.codyverse.server.avatar.entity.SlotType;

import java.util.List;

public record AvatarItems(List<Item> items) {

    public record Item(String id, String name, SlotType slotType) {
    }
}
