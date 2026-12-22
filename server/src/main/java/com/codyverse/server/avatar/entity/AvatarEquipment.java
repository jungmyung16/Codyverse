package com.codyverse.server.avatar.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "avatar_equipment")
public class AvatarEquipment {

    @EmbeddedId
    private AvatarEquipmentId id;

    @Column(name = "item_id", nullable = false)
    private String itemId;

    protected AvatarEquipment() {
    }

    public AvatarEquipment(long userId, SlotType slotType, String itemId) {
        this.id = new AvatarEquipmentId(userId, slotType);
        this.itemId = itemId;
    }

    public SlotType getSlotType() {
        return id.getSlotType();
    }

    public String getItemId() {
        return itemId;
    }

    public void changeItem(String itemId) {
        this.itemId = itemId;
    }
}
