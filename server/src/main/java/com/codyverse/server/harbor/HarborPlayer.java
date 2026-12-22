package com.codyverse.server.harbor;

import com.codyverse.server.avatar.dto.Equipment;

public record HarborPlayer(String playerId, String displayName, double x, double y,
                           Direction direction, boolean moving, Equipment equipment) {

    public HarborPlayer at(double x, double y, Direction direction, boolean moving) {
        return new HarborPlayer(playerId, displayName, x, y, direction, moving, equipment);
    }

    public HarborPlayer withEquipment(Equipment equipment) {
        return new HarborPlayer(playerId, displayName, x, y, direction, moving, equipment);
    }

    public boolean within(HarborPlayer other, double radius) {
        double dx = x - other.x;
        double dy = y - other.y;
        return dx * dx + dy * dy <= radius * radius;
    }
}
