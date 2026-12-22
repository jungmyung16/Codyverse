package com.codyverse.server.avatar.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "avatar_items")
public class AvatarItem {

    @Id
    private String id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "slot_type", nullable = false)
    private SlotType slotType;

    protected AvatarItem() {
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public SlotType getSlotType() {
        return slotType;
    }
}
