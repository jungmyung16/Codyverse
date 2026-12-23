package com.codyverse.server.avatar.controller;

import com.codyverse.server.auth.principal.CodyversePrincipal;
import com.codyverse.server.avatar.dto.AvatarItems;
import com.codyverse.server.avatar.dto.Appearance;
import com.codyverse.server.avatar.dto.Equipment;
import com.codyverse.server.avatar.service.AvatarEquipmentService;
import com.codyverse.server.avatar.service.AvatarItemService;
import com.codyverse.server.global.exception.BusinessException;
import com.codyverse.server.global.exception.ErrorCode;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/avatar")
public class AvatarController {

    private final AvatarItemService items;
    private final AvatarEquipmentService equipment;

    public AvatarController(AvatarItemService items, AvatarEquipmentService equipment) {
        this.items = items;
        this.equipment = equipment;
    }

    @GetMapping("/items")
    AvatarItems getItems() {
        return items.getItems();
    }

    @PutMapping("/equipment")
    Equipment saveEquipment(@AuthenticationPrincipal CodyversePrincipal user, @RequestBody JsonNode body) {
        return equipment.saveEquipment(user.playerId(), readEquipment(body));
    }

    @GetMapping("/appearance")
    Appearance getAppearance(@AuthenticationPrincipal CodyversePrincipal user) {
        return equipment.getAppearance(user.playerId());
    }

    @PutMapping("/appearance")
    Appearance saveAppearance(@AuthenticationPrincipal CodyversePrincipal user, @RequestBody JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 2) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        String avatarId = readSlot(body, "avatarId");
        return equipment.saveAppearance(user.playerId(), new Appearance(avatarId, readEquipment(body.get("equipment"))));
    }

    private Equipment readEquipment(JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 3) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        return new Equipment(readSlot(body, "hat"), readSlot(body, "faceAccessory"), readSlot(body, "handheld"));
    }

    private String readSlot(JsonNode body, String name) {
        JsonNode value = body.get(name);
        if (value == null || (!value.isNull() && !value.isString())) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        return value.isNull() ? null : value.asString();
    }
}
