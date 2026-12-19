package com.codyverse.server.user.repository;

import com.codyverse.server.user.entity.User;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends Repository<User, Long> {

    @Query(value = """
            INSERT INTO users (discord_user_id, display_name)
            VALUES (:discordUserId, :displayName)
            ON CONFLICT (discord_user_id) DO UPDATE
            SET display_name = EXCLUDED.display_name
            RETURNING id, discord_user_id, display_name
            """, nativeQuery = true)
    User upsertByDiscordUserId(@Param("discordUserId") String discordUserId,
                               @Param("displayName") String displayName);
}
