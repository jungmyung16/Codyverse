package com.codyverse.server.avatar.repository;

import com.codyverse.server.avatar.entity.AvatarItem;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;

public interface AvatarItemRepository extends Repository<AvatarItem, String> {

    List<AvatarItem> findAll();

    Optional<AvatarItem> findById(String id);
}
