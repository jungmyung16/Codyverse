package com.codyverse.server.harbor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HarborMapTest {

    private final ObjectMapper json = new ObjectMapper();
    private static final String MAP = """
            {
              "properties":[{"name":"mapId","value":"test-port"}],
              "width":10,"height":8,"tilewidth":16,"tileheight":16,
              "layers":[
                {"name":"collision","type":"objectgroup","objects":[
                  {"name":"box","x":40,"y":40,"width":16,"height":16}
                ]},
                {"name":"spawns","type":"objectgroup","objects":[
                  {"name":"default","point":true,"x":6,"y":4,
                   "properties":[{"name":"direction","value":"LEFT"}]},
                  {"name":"other","point":true,"x":34,"y":48,
                   "properties":[{"name":"direction","value":"DOWN"}]}
                ]}
              ]
            }
            """;

    @Test
    void loadsPackagedSharedMap() throws IOException {
        var map = new HarborMapConfig().harborMap(json);
        assertThat(map.mapId()).isEqualTo("harbor");
        assertThat(map.tileWidth()).isEqualTo(16);
        assertThat(map.tileHeight()).isEqualTo(16);
        assertThat(map.alternatives()).isNotEmpty();
        assertThat(map.obstacles()).isNotEmpty();
    }

    @Test
    void touchingAnEdgeIsAllowedButOverlapIsNot() {
        var map = HarborMapConfig.parse(json.readTree(MAP));
        assertThat(map.entrance().direction()).isEqualTo(HarborMap.Direction.LEFT);
        assertThat(map.alternatives()).containsExactly(
                new HarborMap.Spawn("other", 34, 48, HarborMap.Direction.DOWN));
        assertThat(map.canStandAt(154, 124)).isTrue();
        assertThat(map.canStandAt(154.1, 124)).isFalse();
        assertThat(map.canStandAt(154, 124.1)).isFalse();
        assertThat(map.canStandAt(34.1, 48)).isFalse();
        assertThat(map.canStandAt(48, 60)).isTrue();
        assertThat(map.canStandAt(48, 59.9)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"collision, offsetx", "spawns, offsety"})
    void rejectsLayerOffsets(String layer, String offset) {
        String name = "\"name\":\"" + layer + "\"";
        String shifted = MAP.replace(name, name + ",\"" + offset + "\":16");
        assertThatThrownBy(() -> HarborMapConfig.parse(json.readTree(shifted)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(layer).hasMessageContaining(offset);
    }

    @ParameterizedTest
    @CsvSource({
            "mapId, missing, mapId",
            "tilewidth, missing, tilewidth",
            "default, unknown, default",
            "other, default, default",
            "LEFT, invalid, default",
            "collision, missing, collision",
            "16, 0, tilewidth",
            "40, -1, collision",
            "34, 35, other",
            "\"x\":6, \"x\":null, x",
            "\"x\":6, \"x\":5, default",
            "\"width\":16, \"width\":0, collision"
    })
    void rejectsInvalidMap(String original, String replacement, String reason) {
        String invalid = MAP.replace(original, replacement);
        assertThatThrownBy(() -> HarborMapConfig.parse(json.readTree(invalid)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("harbor.json").hasMessageContaining(reason);
    }
}
