package com.codyverse.server.harbor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public final class HarborMap {

    private static final double HALF_WIDTH = 6;
    private static final double HALF_HEIGHT = 4;

    private final String mapId;
    private final double width;
    private final double height;
    private final List<Rectangle> obstacles;
    private final Spawn defaultSpawn;
    private final List<Spawn> spawns;

    @Autowired
    public HarborMap(ObjectMapper json) throws IOException {
        this(readMap(json));
    }

    HarborMap(JsonNode map) {
        require(map != null && map.isObject(), "맵 JSON 객체가 필요합니다.");
        require("orthogonal".equals(map.path("orientation").asString())
                && map.path("infinite").isBoolean() && !map.path("infinite").asBoolean(), "유한 직교 맵이 필요합니다.");
        mapId = property(map, "mapId");
        require("harbor".equals(mapId), "mapId는 harbor여야 합니다.");
        width = pixelSize(map, "width", "tilewidth");
        height = pixelSize(map, "height", "tileheight");

        var rectangles = new ArrayList<Rectangle>();
        for (JsonNode object : objects(map, "collision")) {
            require(!object.has("polygon") && !object.has("polyline") && !object.has("ellipse")
                    && !object.has("point") && !object.has("gid")
                    && (!object.has("rotation") || number(object, "rotation") == 0),
                    "collision 영역은 회전하지 않은 사각형이어야 합니다.");
            double x = number(object, "x");
            double y = number(object, "y");
            double w = number(object, "width");
            double h = number(object, "height");
            require(x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= width && y + h <= height,
                    "collision 영역은 맵 내부의 유효한 사각형이어야 합니다: " + object.path("name").asString(""));
            rectangles.add(new Rectangle(x, y, w, h));
        }
        obstacles = List.copyOf(rectangles);

        var candidates = new ArrayList<Spawn>();
        Set<String> names = new HashSet<>();
        Spawn representative = null;
        for (JsonNode object : objects(map, "spawns")) {
            require(object.path("point").isBoolean() && object.path("point").asBoolean(),
                    "시작점은 Tiled 점 오브젝트여야 합니다.");
            String name = string(object, "name");
            String direction = property(object, "direction");
            Direction facing;
            try {
                facing = Direction.valueOf(direction);
            } catch (IllegalArgumentException ex) {
                throw invalid(name + " 시작 방향 오류: " + direction);
            }
            var spawn = new Spawn(name, number(object, "x"), number(object, "y"), facing);
            require(names.add(name) && canStandAt(spawn.x, spawn.y), "잘못되었거나 중복된 시작점: " + name);
            if ("default".equals(name)) {
                representative = spawn;
            } else {
                candidates.add(spawn);
            }
        }
        require(representative != null && !candidates.isEmpty(), "default 시작점과 분산 시작점이 필요합니다.");
        defaultSpawn = representative;
        spawns = candidates.stream().sorted(Comparator.comparing(Spawn::name)).toList();
    }

    public String mapId() { return mapId; }
    public double width() { return width; }
    public double height() { return height; }
    public Spawn defaultSpawn() { return defaultSpawn; }
    public List<Spawn> spawns() { return spawns; }

    public Spawn chooseSpawn(Collection<HarborPlayer> players) {
        return spawns.stream().min(Comparator.comparingLong(spawn -> players.stream()
                .filter(player -> Math.abs(player.x() - spawn.x) < HALF_WIDTH * 2
                        && Math.abs(player.y() - spawn.y) < HALF_HEIGHT * 2)
                .count())).orElseThrow();
    }

    public boolean canStandAt(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y)
                || x - HALF_WIDTH < 0 || x + HALF_WIDTH > width
                || y - HALF_HEIGHT < 0 || y + HALF_HEIGHT > height) {
            return false;
        }
        return obstacles.stream().noneMatch(rect -> rect.contains(x, y));
    }

    // 직선이 막히면 클라이언트의 축별 이동으로 도달할 수 있는지도 확인한다.
    public double travelDistance(double fromX, double fromY, double x, double y) {
        if (!canStandAt(fromX, fromY) || !canStandAt(x, y)) {
            return Double.POSITIVE_INFINITY;
        }
        if (clearSegment(fromX, fromY, x, y)) {
            return Math.hypot(x - fromX, y - fromY);
        }
        if ((clearSegment(fromX, fromY, x, fromY) && clearSegment(x, fromY, x, y))
                || (clearSegment(fromX, fromY, fromX, y) && clearSegment(fromX, y, x, y))) {
            return Math.abs(x - fromX) + Math.abs(y - fromY);
        }
        return Double.POSITIVE_INFINITY;
    }

    private boolean clearSegment(double fromX, double fromY, double x, double y) {
        return obstacles.stream().noneMatch(rect -> rect.crosses(fromX, fromY, x, y));
    }

    public record Spawn(String name, double x, double y, Direction direction) {}

    private record Rectangle(double x, double y, double width, double height) {

        boolean contains(double px, double py) {
            return px > x - HALF_WIDTH && px < x + width + HALF_WIDTH
                    && py > y - HALF_HEIGHT && py < y + height + HALF_HEIGHT;
        }

        // 발 사각형만큼 충돌 사각형을 확장한 뒤 선분이 내부에 진입하는지 검사한다.
        boolean crosses(double fromX, double fromY, double toX, double toY) {
            double[] horizontal = interval(fromX, toX, x - HALF_WIDTH, x + width + HALF_WIDTH);
            double[] vertical = interval(fromY, toY, y - HALF_HEIGHT, y + height + HALF_HEIGHT);
            return Math.max(0, Math.max(horizontal[0], vertical[0]))
                    < Math.min(1, Math.min(horizontal[1], vertical[1]));
        }

        private static double[] interval(double from, double to, double min, double max) {
            if (from == to) {
                return min < from && from < max
                        ? new double[]{Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}
                        : new double[]{1, 0};
            }
            double first = (min - from) / (to - from);
            double second = (max - from) / (to - from);
            return new double[]{Math.min(first, second), Math.max(first, second)};
        }
    }

    private static JsonNode readMap(ObjectMapper json) throws IOException {
        try (var input = new ClassPathResource("maps/harbor.json").getInputStream()) {
            return json.readTree(input);
        }
    }

    private static JsonNode objects(JsonNode map, String name) {
        var layer = named(map, "layers", name);
        for (String key : List.of("x", "y", "offsetx", "offsety")) {
            JsonNode offset = layer.path(key);
            require(!layer.has(key) || (offset.isNumber() && offset.asDouble() == 0),
                    name + " 레이어의 " + key + " 값은 0이어야 합니다.");
        }
        JsonNode objects = layer.path("objects");
        require("objectgroup".equals(layer.path("type").asString()) && objects.isArray() && !objects.isEmpty(),
                name + " 레이어에 객체가 필요합니다.");
        return objects;
    }

    private static String property(JsonNode object, String name) {
        return string(named(object, "properties", name), "value");
    }

    private static JsonNode named(JsonNode node, String field, String name) {
        JsonNode items = node.path(field);
        require(items.isArray(), field + " 배열 누락: " + name);
        JsonNode found = null;
        for (JsonNode item : items) {
            if (name.equals(item.path("name").asString(""))) {
                require(found == null, field + " 중복: " + name);
                found = item;
            }
        }
        require(found != null, field + " 항목 누락: " + name);
        return found;
    }

    private static String string(JsonNode node, String name) {
        JsonNode value = node.path(name);
        require(value.isString() && !value.asString().isBlank(), "잘못된 문자열: " + name);
        return value.asString();
    }

    private static double number(JsonNode node, String name) {
        JsonNode value = node.path(name);
        require(value.isNumber() && Double.isFinite(value.asDouble()), "잘못된 숫자: " + name);
        return value.asDouble();
    }

    private static int positiveInt(JsonNode node, String name) {
        JsonNode value = node.path(name);
        require(value.isIntegralNumber() && value.canConvertToInt() && value.asInt() > 0,
                name + " 값은 양의 정수여야 합니다.");
        return value.asInt();
    }

    private static int pixelSize(JsonNode map, String size, String tileSize) {
        long pixels = (long) positiveInt(map, size) * positiveInt(map, tileSize);
        require(pixels <= Integer.MAX_VALUE, size + " 픽셀 크기가 허용 범위를 벗어났습니다.");
        return (int) pixels;
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw invalid(message);
        }
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException("maps/harbor.json: " + message);
    }
}
