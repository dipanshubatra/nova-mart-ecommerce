package com.app.security.ratelimit;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RateLimitService {

    private final Map<String, Bucket> loginBuckets = new ConcurrentHashMap<>();
    private final Map<String, Bucket> forgotBuckets = new ConcurrentHashMap<>();
    private final Map<String, Bucket> registerBuckets = new ConcurrentHashMap<>();

    public Bucket resolveLoginBucket(String ip) {
        // Rate limit: 5 login attempts per 10 minutes per IP
        return loginBuckets.computeIfAbsent(ip, k ->
                Bucket.builder()
                        .addLimit(Bandwidth.classic(5, Refill.intervally(5, Duration.ofMinutes(10))))
                        .build()
        );
    }

    public Bucket resolveForgotBucket(String ip) {
        // Rate limit: 3 password reset requests per 10 minutes per IP
        return forgotBuckets.computeIfAbsent(ip, k ->
                Bucket.builder()
                        .addLimit(Bandwidth.classic(3, Refill.intervally(3, Duration.ofMinutes(10))))
                        .build()
        );
    }

    public Bucket resolveRegisterBucket(String ip) {
        // Rate limit: 5 registration attempts per 5 minutes per IP
        return registerBuckets.computeIfAbsent(ip, k ->
                Bucket.builder()
                        .addLimit(Bandwidth.classic(5, Refill.intervally(5, Duration.ofMinutes(5))))
                        .build()
        );
    }

    public Bucket resolveResendOtpBuckket(String ip ){
        // Rate limit: 3 OTP resend requests per 10 minutes per IP
        return registerBuckets.computeIfAbsent(ip,k->
                Bucket.builder()
                        .addLimit(Bandwidth.classic(3,Refill.intervally(3,Duration.ofMinutes(10))))
                        .build()
        );
    }
        
}