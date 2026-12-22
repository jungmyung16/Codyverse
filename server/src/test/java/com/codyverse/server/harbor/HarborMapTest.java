package com.codyverse.server.harbor;

import com.codyverse.server.avatar.dto.Equipment;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class HarborMapTest {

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
                    false, Equipment.EMPTY));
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
        var sender = new HarborPlayer("1", "발신자", 100, 100, Direction.UP, false, Equipment.EMPTY);
        assertThat(sender.within(sender.at(228, 100, Direction.UP, false), 128)).isTrue();
        assertThat(sender.within(sender.at(228.01, 100, Direction.UP, false), 128)).isFalse();
        assertThat(sender.within(sender.at(196, 196, Direction.UP, false), 128)).isFalse();
    }
}
