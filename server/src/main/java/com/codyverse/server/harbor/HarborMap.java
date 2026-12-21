package com.codyverse.server.harbor;

import java.util.List;

record HarborMap(String mapId, int width, int height, int tileWidth, int tileHeight,
                 Spawn entrance, List<Spawn> alternatives, List<Obstacle> obstacles) {

    // Phaser의 harborCollision.ts와 동일하게 발 중앙 주위 12×8px만 검사한다.
    private static final int HALF_WIDTH = 6;
    private static final int HALF_HEIGHT = 4;

    enum Direction { UP, DOWN, LEFT, RIGHT }

    record Spawn(String name, double x, double y, Direction direction) {}

    record Obstacle(double x, double y, double width, double height) {}

    boolean canStandAt(double x, double y) {
        double left = x - HALF_WIDTH;
        double right = x + HALF_WIDTH;
        double top = y - HALF_HEIGHT;
        double bottom = y + HALF_HEIGHT;
        return left >= 0 && right <= width && top >= 0 && bottom <= height
                && obstacles.stream().noneMatch(rect ->
                left < rect.x + rect.width && right > rect.x
                        && top < rect.y + rect.height && bottom > rect.y);
    }
}
