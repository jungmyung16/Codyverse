package com.codyverse.server.user.repository;

import com.codyverse.server.user.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends Repository<User, Long> {

    Optional<User> findById(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :userId")
    Optional<User> findByIdForUpdate(@Param("userId") long userId);

    @Query(value = """
            INSERT INTO users (discord_user_id, display_name)
            VALUES (:discordUserId, :displayName)
            ON CONFLICT (discord_user_id) DO UPDATE
            SET display_name = EXCLUDED.display_name
            RETURNING id, discord_user_id, display_name, avatar_id
            """, nativeQuery = true)
    User upsertByDiscordUserId(@Param("discordUserId") String discordUserId,
                               @Param("displayName") String displayName);
}
