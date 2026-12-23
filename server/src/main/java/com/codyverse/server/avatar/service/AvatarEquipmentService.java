package com.codyverse.server.avatar.service;

import com.codyverse.server.avatar.dto.Equipment;
import com.codyverse.server.avatar.dto.Appearance;
import com.codyverse.server.avatar.entity.AvatarEquipment;
import com.codyverse.server.avatar.entity.SlotType;
import com.codyverse.server.avatar.event.AvatarEquipmentSaved;
import com.codyverse.server.avatar.repository.AvatarEquipmentRepository;
import com.codyverse.server.avatar.repository.AvatarItemRepository;
import com.codyverse.server.global.exception.BusinessException;
import com.codyverse.server.global.exception.ErrorCode;
import com.codyverse.server.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

@Service
public class AvatarEquipmentService {

    private static final Logger log = LoggerFactory.getLogger(AvatarEquipmentService.class);
    private static final Set<String> AVATAR_IDS = Set.of("harbor-spirit", "baby-seal", "sea-otter");
    private final AvatarItemRepository items;
    private final AvatarEquipmentRepository equipment;
    private final UserRepository users;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate writeTransaction;

    public AvatarEquipmentService(AvatarItemRepository items, AvatarEquipmentRepository equipment,
                                  UserRepository users, ApplicationEventPublisher events,
                                  PlatformTransactionManager transactionManager) {
        this.items = items;
        this.equipment = equipment;
        this.users = users;
        this.events = events;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public Equipment getEquipment(long userId) {
        Map<SlotType, String> slots = new EnumMap<>(SlotType.class);
        for (AvatarEquipment row : equipment.findByUserId(userId)) {
            slots.put(row.getSlotType(), row.getItemId());
        }
        return new Equipment(slots.get(SlotType.HAT), slots.get(SlotType.FACE_ACCESSORY), slots.get(SlotType.HANDHELD));
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ)
    public Appearance getAppearance(long userId) {
        var user = users.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SESSION_REQUIRED));
        return new Appearance(user.getAvatarId(), getEquipment(userId));
    }

    public Equipment saveEquipment(long userId, Equipment requested) {
        save(userId, null, requested);
        return requested;
    }

    public Appearance saveAppearance(long userId, Appearance requested) {
        if (requested.avatarId() == null || !AVATAR_IDS.contains(requested.avatarId())) {
            throw new BusinessException(ErrorCode.INVALID_AVATAR);
        }
        save(userId, requested.avatarId(), requested.equipment());
        return requested;
    }

    private void save(long userId, String avatarId, Equipment requested) {
        // 커밋과 DB 연결 반환까지 완료한 뒤 실시간 상태를 갱신한다.
        writeTransaction.executeWithoutResult(status -> replaceEquipment(userId, avatarId, requested));
        try {
            events.publishEvent(new AvatarEquipmentSaved(userId));
        } catch (RuntimeException ex) {
            log.warn("코디 저장 후 변경 이벤트를 처리하지 못했습니다. playerId={}", userId, ex);
        }
    }

    private void replaceEquipment(long userId, String avatarId, Equipment requested) {
        // 기존 장착 행이 없어도 사용자 행을 기준으로 동시 저장을 직렬화한다.
        var user = users.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SESSION_REQUIRED));
        for (SlotType slot : SlotType.values()) {
            validateItem(slot, requested.itemId(slot));
        }

        if (avatarId != null) user.changeAvatar(avatarId);

        Map<SlotType, AvatarEquipment> current = new EnumMap<>(SlotType.class);
        for (AvatarEquipment row : equipment.findByUserId(userId)) {
            current.put(row.getSlotType(), row);
        }
        for (SlotType slot : SlotType.values()) {
            String itemId = requested.itemId(slot);
            AvatarEquipment row = current.get(slot);
            if (itemId == null) {
                if (row != null) {
                    equipment.delete(row);
                }
            } else if (row == null) {
                equipment.save(new AvatarEquipment(userId, slot, itemId));
            } else {
                row.changeItem(itemId);
            }
        }
    }

    private void validateItem(SlotType slot, String itemId) {
        if (itemId != null && (itemId.isBlank()
                || items.findById(itemId).filter(item -> item.getSlotType() == slot).isEmpty())) {
            throw new BusinessException(ErrorCode.INVALID_EQUIPMENT);
        }
    }
}
