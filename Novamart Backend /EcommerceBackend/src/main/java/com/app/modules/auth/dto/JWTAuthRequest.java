package com.app.modules.auth.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Data;

@Data
public class JWTAuthRequest {
	@JsonAlias("email")
	private String username;  // email
	private String password;
}