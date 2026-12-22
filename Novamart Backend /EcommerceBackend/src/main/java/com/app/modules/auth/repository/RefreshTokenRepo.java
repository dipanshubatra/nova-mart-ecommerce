package com.app.modules.auth.repository;

import com.app.modules.auth.entity.RefreshToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;

import java.util.Optional;

public interface RefreshTokenRepo extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByToken(String token);
    @Modifying
    @Transactional
    void deleteByToken(String token);
    @Modifying
    @Transactional
    void deleteByEmail(String email);
}