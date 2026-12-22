package com.app.modules.auth.dto;

import com.app.modules.user.dto.UserDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
@Schema(description = "Login response containing JWT tokens and user info")
public class JWTAuthResponse {

	@Schema(description = "Short-lived JWT access token")
	private String accessToken;

	@Schema(description = "Long-lived refresh token, valid for 7 days")
	private String refreshToken;

	@Schema(description = "Logged-in user details")
	private UserDTO user;
}