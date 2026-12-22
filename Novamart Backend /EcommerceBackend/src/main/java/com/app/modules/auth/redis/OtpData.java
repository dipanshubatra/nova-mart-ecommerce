// com/app/modules/auth/redis/OtpData.java
package com.app.modules.auth.redis;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OtpData implements Serializable {
    private String otp;
    private String token;          // only used for email-verification link flow
    private int attemptCount;
    private long lastResentAt;     // epoch millis; 0 if never resent
}