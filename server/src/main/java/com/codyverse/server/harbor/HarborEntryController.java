package com.codyverse.server.harbor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HarborEntryController {

    private final HarborMap map;

    HarborEntryController(HarborMap map) {
        this.map = map;
    }

    @GetMapping("/api/harbor/entry")
    Entry entry() {
        var spawn = map.entrance();
        // 코디 저장 기능 연동 전에는 세 슬롯 모두 미착용이다.
        return new Entry(map.mapId(), spawn.x(), spawn.y(), spawn.direction(),
                new Equipment(null, null, null));
    }

    record Entry(String mapId, double x, double y, HarborMap.Direction direction, Equipment equipment) {}

    record Equipment(String hat, String faceAccessory, String handheld) {}
}
