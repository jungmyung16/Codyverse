package com.codyverse.server.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "discord_user_id", nullable = false, unique = true)
    private String discordUserId;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "avatar_id")
    private String avatarId;

    protected User() {
    }

    public Long getId() {
        return id;
    }

    public String getDiscordUserId() {
        return discordUserId;
    }

    public String getAvatarId() {
        return avatarId;
    }

    public void changeAvatar(String avatarId) {
        this.avatarId = avatarId;
    }

    public String getDisplayName() {
        return displayName;
    }
}
