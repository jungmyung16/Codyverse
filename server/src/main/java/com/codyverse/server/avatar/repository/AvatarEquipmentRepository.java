package com.codyverse.server.avatar.repository;

import com.codyverse.server.avatar.entity.AvatarEquipment;
import com.codyverse.server.avatar.entity.AvatarEquipmentId;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AvatarEquipmentRepository extends Repository<AvatarEquipment, AvatarEquipmentId> {

    @Query("select e from AvatarEquipment e where e.id.userId = :userId")
    List<AvatarEquipment> findByUserId(@Param("userId") long userId);

    <S extends AvatarEquipment> S save(S equipment);

    void delete(AvatarEquipment equipment);
}
