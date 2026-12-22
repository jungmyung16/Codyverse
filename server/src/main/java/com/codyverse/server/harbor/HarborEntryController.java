package com.codyverse.server.harbor;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.avatar.dto.Equipment;
import com.codyverse.server.avatar.service.AvatarEquipmentService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HarborEntryController {

    private final HarborMap map;
    private final AvatarEquipmentService equipment;

    HarborEntryController(HarborMap map, AvatarEquipmentService equipment) {
        this.map = map;
        this.equipment = equipment;
    }

    @GetMapping("/api/harbor/entry")
    Entry entry(@AuthenticationPrincipal CodyversePrincipal user) {
        var spawn = map.defaultSpawn();
        return new Entry(map.mapId(), spawn.x(), spawn.y(), spawn.direction(),
                equipment.getEquipment(user.playerId()));
    }

    record Entry(String mapId, double x, double y, Direction direction, Equipment equipment) {}
}
