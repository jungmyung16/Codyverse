package com.codyverse.server.harbor;

import com.codyverse.server.avatar.dto.Equipment;
import com.codyverse.server.avatar.dto.Appearance;

public record HarborPlayer(String playerId, String displayName, double x, double y,
                           Direction direction, boolean moving, String avatarId, Equipment equipment) {

    public HarborPlayer at(double x, double y, Direction direction, boolean moving) {
        return new HarborPlayer(playerId, displayName, x, y, direction, moving, avatarId, equipment);
    }

    public HarborPlayer withAppearance(Appearance appearance) {
        return new HarborPlayer(playerId, displayName, x, y, direction, moving, appearance.avatarId(), appearance.equipment());
    }

    public boolean within(HarborPlayer other, double radius) {
        double dx = x - other.x;
        double dy = y - other.y;
        return dx * dx + dy * dy <= radius * radius;
    }
}
