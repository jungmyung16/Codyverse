package com.codyverse.server.user.service;

import com.codyverse.server.user.entity.User;
import com.codyverse.server.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

@Service
public class UserService {

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional
    public User registerOrUpdate(String discordUserId, String displayName) {
        Assert.hasText(discordUserId, "디스코드 사용자 ID가 필요합니다.");
        Assert.hasText(displayName, "표시 이름이 필요합니다.");
        return userRepository.upsertByDiscordUserId(discordUserId, displayName);
    }
}
