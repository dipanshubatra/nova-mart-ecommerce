package com.app.modules.auth.service;

import com.app.modules.auth.redis.OtpData;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TokenStoreService {

    private static final String VERIFY_PREFIX      = "otp:verify:";
    private static final String VERIFY_LINK_PREFIX = "otp:vtoken:";
    private static final String RESET_PREFIX       = "otp:reset:";

    private static final Duration OTP_TTL     = Duration.ofMinutes(10);
    private static final Duration RESEND_COOL = Duration.ofMinutes(3);

    private final RedisTemplate<String, Object> redisTemplate;

    // ── Email verification ────────────────────────────────────────────────

    public OtpData createVerificationOtp(String email) {
        String otp   = generateOtp();
        String token = UUID.randomUUID().toString();
        OtpData data = new OtpData(otp, token, 0, 0L);
        redisTemplate.opsForValue().set(VERIFY_PREFIX + email, data, OTP_TTL);
        redisTemplate.opsForValue().set(VERIFY_LINK_PREFIX + token, email, OTP_TTL);
        return data;
    }

    public Optional<OtpData> getVerificationOtp(String email) {
        return Optional.ofNullable(
                (OtpData) redisTemplate.opsForValue().get(VERIFY_PREFIX + email));
    }

    public Optional<String> getEmailByLinkToken(String token) {
        return Optional.ofNullable(
                (String) redisTemplate.opsForValue().get(VERIFY_LINK_PREFIX + token));
    }

    public void saveVerificationOtp(String email, OtpData data) {
        redisTemplate.opsForValue().set(VERIFY_PREFIX + email, data, OTP_TTL);
    }

    public void deleteVerificationOtp(String email) {
        OtpData existing = (OtpData) redisTemplate.opsForValue().get(VERIFY_PREFIX + email);
        if (existing != null && existing.getToken() != null) {
            redisTemplate.delete(VERIFY_LINK_PREFIX + existing.getToken());
        }
        redisTemplate.delete(VERIFY_PREFIX + email);
    }

    public boolean isResendCoolingDown(String email) {
        OtpData data = (OtpData) redisTemplate.opsForValue().get(VERIFY_PREFIX + email);
        if (data == null || data.getLastResentAt() == 0L) return false;
        return System.currentTimeMillis() - data.getLastResentAt() < RESEND_COOL.toMillis();
    }

    public long resendCooldownRemainingSecs(String email) {
        OtpData data = (OtpData) redisTemplate.opsForValue().get(VERIFY_PREFIX + email);
        if (data == null) return 0;
        long elapsed = System.currentTimeMillis() - data.getLastResentAt();
        return (RESEND_COOL.toMillis() - elapsed) / 1000;
    }

    // ── Password reset ────────────────────────────────────────────────────

    public OtpData createResetOtp(String email) {
        OtpData data = new OtpData(generateOtp(), null, 0, 0L);
        redisTemplate.opsForValue().set(RESET_PREFIX + email, data, OTP_TTL);
        return data;
    }

    public Optional<OtpData> getResetOtp(String email) {
        return Optional.ofNullable(
                (OtpData) redisTemplate.opsForValue().get(RESET_PREFIX + email));
    }

    public void saveResetOtp(String email, OtpData data) {
        redisTemplate.opsForValue().set(RESET_PREFIX + email, data, OTP_TTL);
    }

    public void deleteResetOtp(String email) {
        redisTemplate.delete(RESET_PREFIX + email);
    }

    private String generateOtp() {
        return String.valueOf((int) (Math.random() * 900_000) + 100_000);
    }
}