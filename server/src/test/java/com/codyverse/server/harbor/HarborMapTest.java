package com.codyverse.server.harbor;

import com.codyverse.server.avatar.dto.Equipment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HarborMapTest {

    private final ObjectMapper json = new ObjectMapper();
    private static final String MAP = """
            {
              "orientation":"orthogonal","infinite":false,
              "properties":[{"name":"mapId","value":"harbor"}],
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
    void readsSharedMapAndDistributesPlayersBeforeSharingSpawns() throws Exception {
        var map = new HarborMap(new ObjectMapper());
        assertThat(map.mapId()).isEqualTo("harbor");
        assertThat(map.width()).isEqualTo(896);
        assertThat(map.height()).isEqualTo(576);
        assertThat(map.defaultSpawn().x()).isEqualTo(328);
        assertThat(map.defaultSpawn().y()).isEqualTo(424);
        assertThat(map.spawns()).hasSize(8);
        var players = new ArrayList<HarborPlayer>();
        for (int i = 0; i < map.spawns().size(); i++) {
            var spawn = map.chooseSpawn(players);
            assertThat(spawn).isEqualTo(map.spawns().get(i));
            players.add(new HarborPlayer(Integer.toString(i), "산책자", spawn.x(), spawn.y(), spawn.direction(),
                    false, "harbor-spirit", Equipment.EMPTY));
        }
        assertThat(map.chooseSpawn(players)).isEqualTo(map.spawns().getFirst());
        players.removeFirst();
        assertThat(map.chooseSpawn(players)).isEqualTo(map.spawns().getFirst());
    }

    @Test
    void rejectsWallsAndCrossingEvenWhenDestinationIsWalkable() throws Exception {
        var map = new HarborMap(new ObjectMapper());
        assertThat(map.canStandAt(392, 156)).isTrue();
        assertThat(map.canStandAt(392, 180)).isTrue();
        assertThat(map.canStandAt(392, 160)).isFalse();
        assertThat(map.travelDistance(392, 156, 392, 180)).isEqualTo(Double.POSITIVE_INFINITY);
        assertThat(map.travelDistance(296, 424, 296, 416)).isEqualTo(8);
        assertThat(map.travelDistance(378, 164, 392, 154)).isEqualTo(24);
        assertThat(map.canStandAt(-1, 424)).isFalse();
        assertThat(map.canStandAt(Double.NaN, 424)).isFalse();
    }

    @Test
    void waveIncludesBoundaryButExcludesFartherPlayers() {
        var sender = new HarborPlayer("1", "발신자", 100, 100, Direction.UP, false, "harbor-spirit", Equipment.EMPTY);
        assertThat(sender.within(sender.at(228, 100, Direction.UP, false), 128)).isTrue();
        assertThat(sender.within(sender.at(228.01, 100, Direction.UP, false), 128)).isFalse();
        assertThat(sender.within(sender.at(196, 196, Direction.UP, false), 128)).isFalse();
    }

    @Test
    void touchingAnEdgeIsAllowedButOverlapIsNot() {
        var map = new HarborMap(json.readTree(MAP));
        assertThat(map.defaultSpawn().direction()).isEqualTo(Direction.LEFT);
        assertThat(map.spawns()).containsExactly(
                new HarborMap.Spawn("other", 34, 48, Direction.DOWN));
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
        assertThatThrownBy(() -> new HarborMap(json.readTree(shifted)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(layer).hasMessageContaining(offset);
    }

    @ParameterizedTest
    @CsvSource({
            "mapId, missing, mapId",
            "harbor, test-port, mapId",
            "orthogonal, isometric, 직교",
            "false, true, 유한",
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
        assertThatThrownBy(() -> new HarborMap(json.readTree(invalid)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("harbor.json").hasMessageContaining(reason);
    }
}
