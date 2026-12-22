package com.app.common.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.Map;

@Data
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Standard API error response format")
public class APIResponse {
	@Schema(description = "HTTP status code", example = "404")
	private int status;

	@Schema(description = "true if request succeeded", example = "false")
	private boolean success;

	@Schema(description = "Human readable message", example = "User not found")
	private String message;

	@Schema(description = "Field-level validation errors, null if none")
	private Map<String, String> errors;

	@Schema(description = "Timestamp of the response", example = "2024-01-15T10:30:00")
	private LocalDateTime timestamp;
}