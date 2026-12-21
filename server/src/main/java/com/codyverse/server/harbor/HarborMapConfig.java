package com.codyverse.server.harbor;

import com.codyverse.server.harbor.HarborMap.Direction;
import com.codyverse.server.harbor.HarborMap.Obstacle;
import com.codyverse.server.harbor.HarborMap.Spawn;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

@Configuration(proxyBeanMethods = false)
class HarborMapConfig {

    @Bean
    HarborMap harborMap(ObjectMapper json) throws IOException {
        try (var input = new ClassPathResource("maps/harbor.json").getInputStream()) {
            return parse(json.readTree(input));
        }
    }

    static HarborMap parse(JsonNode root) {
        String mapId = property(root, "mapId");
        int tileWidth = positiveInt(root, "tilewidth");
        int tileHeight = positiveInt(root, "tileheight");
        int width = Math.multiplyExact(positiveInt(root, "width"), tileWidth);
        int height = Math.multiplyExact(positiveInt(root, "height"), tileHeight);

        var obstacles = new ArrayList<Obstacle>();
        for (var object : objects(root, "collision")) {
            double x = number(object, "x");
            double y = number(object, "y");
            double w = number(object, "width");
            double h = number(object, "height");
            if (x < 0 || y < 0 || w <= 0 || h <= 0 || x + w > width || y + h > height
                    || (object.has("rotation") && number(object, "rotation") != 0)
                    || object.has("polygon") || object.has("polyline") || object.path("ellipse").asBoolean(false)) {
                throw invalid("collision 영역이 유효한 맵 내부 직사각형이 아닙니다: " + object.path("name"));
            }
            obstacles.add(new Obstacle(x, y, w, h));
        }

        var spawns = new LinkedHashMap<String, Spawn>();
        for (var point : objects(root, "spawns")) {
            String name = text(point, "name");
            if (!point.path("point").isBoolean() || !point.get("point").asBoolean() || spawns.containsKey(name)) {
                throw invalid("시작점 형식 또는 이름 중복: " + name);
            }
            String direction = property(point, "direction");
            double x = number(point, "x");
            double y = number(point, "y");
            try {
                spawns.put(name, new Spawn(name, x, y, Direction.valueOf(direction)));
            } catch (IllegalArgumentException ex) {
                throw invalid(name + " 시작 방향 오류: " + direction);
            }
        }
        Spawn entrance = spawns.remove("default");
        if (entrance == null || spawns.isEmpty()) {
            throw invalid("default 시작점과 분산 시작점이 필요합니다.");
        }
        var map = new HarborMap(mapId, width, height, tileWidth, tileHeight, entrance,
                List.copyOf(spawns.values()), List.copyOf(obstacles));
        validateSpawn(map, entrance);
        map.alternatives().forEach(point -> validateSpawn(map, point));
        return map;
    }

    private static void validateSpawn(HarborMap map, Spawn point) {
        if (!map.canStandAt(point.x(), point.y())) {
            throw invalid("맵 경계 또는 장애물과 겹치는 시작점: " + point.name());
        }
    }

    private static JsonNode objects(JsonNode root, String name) {
        var layer = named(root, "layers", name);
        // 객체 좌표를 월드 좌표로 사용하므로 레이어 변위를 조용히 무시하지 않는다.
        for (String key : List.of("x", "y", "offsetx", "offsety")) {
            if (layer.has(key) && number(layer, key) != 0) {
                throw invalid(name + " 레이어의 " + key + " 값은 0이어야 합니다.");
            }
        }
        var objects = layer.path("objects");
        if (!"objectgroup".equals(text(layer, "type")) || !objects.isArray() || objects.isEmpty()) {
            throw invalid(name + " 레이어에 객체가 필요합니다.");
        }
        return objects;
    }

    private static String property(JsonNode node, String name) {
        return text(named(node, "properties", name), "value");
    }

    private static JsonNode named(JsonNode node, String field, String name) {
        var items = node.path(field);
        if (!items.isArray()) {
            throw invalid(field + " 배열 누락: " + name);
        }
        JsonNode found = null;
        for (var item : items) {
            if (name.equals(item.path("name").asString(""))) {
                if (found != null) {
                    throw invalid(field + " 중복: " + name);
                }
                found = item;
            }
        }
        if (found == null) {
            throw invalid(field + " 항목 누락: " + name);
        }
        return found;
    }

    private static String text(JsonNode node, String key) {
        var value = node.path(key);
        if (!value.isString() || value.asString().isBlank()) {
            throw invalid(key + " 문자열 누락 또는 형식 오류");
        }
        return value.asString();
    }

    private static double number(JsonNode node, String key) {
        var value = node.path(key);
        if (!value.isNumber() || !Double.isFinite(value.asDouble())) {
            throw invalid(key + " 좌표 또는 크기 오류: " + node.path("name"));
        }
        return value.asDouble();
    }

    private static int positiveInt(JsonNode node, String key) {
        var value = node.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() <= 0) {
            throw invalid(key + " 값은 양의 정수여야 합니다.");
        }
        return value.asInt();
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException("maps/harbor.json: " + message);
    }
}
