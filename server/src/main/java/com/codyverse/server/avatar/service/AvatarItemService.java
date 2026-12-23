package com.codyverse.server.avatar.service;

import com.codyverse.server.avatar.dto.AvatarItems;
import com.codyverse.server.avatar.entity.AvatarItem;
import com.codyverse.server.avatar.repository.AvatarItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;

@Service
public class AvatarItemService {

    private final AvatarItemRepository items;

    public AvatarItemService(AvatarItemRepository items) {
        this.items = items;
    }

    @Transactional(readOnly = true)
    public AvatarItems getItems() {
        return new AvatarItems(items.findAll().stream()
                .sorted(Comparator.comparing(AvatarItem::getSlotType).thenComparing(AvatarItem::getId))
                .map(item -> new AvatarItems.Item(item.getId(), item.getName(), item.getSlotType()))
                .toList());
    }
}
