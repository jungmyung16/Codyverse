package com.codyverse.server.harbor;

import com.fasterxml.jackson.annotation.JsonInclude;

public record HarborPlayer(String playerId, String displayName, double x, double y,
                           Direction direction, boolean moving, Equipment equipment) {

    public HarborPlayer at(double x, double y, Direction direction, boolean moving) {
        return new HarborPlayer(playerId, displayName, x, y, direction, moving, equipment);
    }

    public boolean within(HarborPlayer other, double radius) {
        double dx = x - other.x;
        double dy = y - other.y;
        return dx * dx + dy * dy <= radius * radius;
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Equipment(String hat, String faceAccessory, String handheld) {
        public static final Equipment EMPTY = new Equipment(null, null, null);
    }
}
