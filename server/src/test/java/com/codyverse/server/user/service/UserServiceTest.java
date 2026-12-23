package com.codyverse.server.user.service;

import com.codyverse.server.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

@SpringBootTest
@Transactional
class UserServiceTest {

    @Autowired
    private UserService users;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void registersUserAndUpdatesOnlyNameOnNextLogin() {
        String discordId = "test-" + UUID.randomUUID();
        User first = users.registerOrUpdate(discordId, "부두");
        assertThat(first.getId()).isNotNull();
        assertThat(first.getDiscordUserId()).isEqualTo(discordId);
        assertThat(first.getDisplayName()).isEqualTo("부두");

        assertThat(first.getAvatarId()).isNull();
        first.changeAvatar("sea-otter");
        entityManager.flush();

        // 재로그인은 이전 요청의 영속성 컨텍스트를 공유하지 않는다.
        entityManager.clear();
        User next = users.registerOrUpdate(discordId, "등대");
        assertThat(next.getId()).isEqualTo(first.getId());
        assertThat(next.getDisplayName()).isEqualTo("등대");
        assertThat(next.getAvatarId()).isEqualTo("sea-otter");
        assertThat(jdbc.queryForList("SELECT display_name FROM users WHERE discord_user_id = ?",
                String.class, discordId)).containsExactly("등대");
    }

    @Test
    void rejectsMissingIdentityOrDisplayName() {
        assertThatIllegalArgumentException().isThrownBy(() -> users.registerOrUpdate(" ", "항구"));
        assertThatIllegalArgumentException().isThrownBy(() -> users.registerOrUpdate("123", null));
    }
}
