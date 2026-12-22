package com.codyverse.server.avatar.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class AvatarEquipmentId implements Serializable {

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "slot_type", nullable = false)
    private SlotType slotType;

    protected AvatarEquipmentId() {
    }

    public AvatarEquipmentId(long userId, SlotType slotType) {
        this.userId = userId;
        this.slotType = slotType;
    }

    public SlotType getSlotType() {
        return slotType;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AvatarEquipmentId id
                && Objects.equals(userId, id.userId) && slotType == id.slotType;
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, slotType);
    }
}
