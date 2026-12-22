package com.app.common.exceptions;

import com.app.common.response.APIResponse;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@RestControllerAdvice
@Hidden
public class MyGlobalExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(MyGlobalExceptionHandler.class);

	@ExceptionHandler(ResourceNotFoundException.class)
	public ResponseEntity<APIResponse> handleResourceNotFoundException(ResourceNotFoundException e) {
		log.warn("Resource not found: {}", e.getMessage());
		return build(HttpStatus.NOT_FOUND, e.getMessage(), null);
	}

	@ExceptionHandler(APIException.class)
	public ResponseEntity<APIResponse> handleAPIException(APIException e) {
		log.warn("API exception: {}", e.getMessage());
		return build(HttpStatus.BAD_REQUEST, e.getMessage(), null);
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<APIResponse> handleValidationException(MethodArgumentNotValidException e) {
		Map<String, String> errors = new HashMap<>();
		e.getBindingResult().getAllErrors().forEach(err -> {
			String field = ((FieldError) err).getField();
			errors.put(field, err.getDefaultMessage());
		});
		log.warn("Validation failed: {}", errors);
		return build(HttpStatus.BAD_REQUEST, "Validation failed", errors);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	public ResponseEntity<APIResponse> handleConstraintViolation(ConstraintViolationException e) {
		Map<String, String> errors = new HashMap<>();
		e.getConstraintViolations().forEach(v -> errors.put(
				v.getPropertyPath().toString(), v.getMessage()
		));
		log.warn("Constraint violation: {}", errors);
		return build(HttpStatus.BAD_REQUEST, "Constraint violation", errors);
	}

	@ExceptionHandler(AuthenticationException.class)
	public ResponseEntity<APIResponse> handleAuthenticationException(AuthenticationException e) {
		log.warn("Authentication failed: {}", e.getMessage());
		return build(HttpStatus.UNAUTHORIZED, e.getMessage(), null);
	}

	@ExceptionHandler(MissingPathVariableException.class)
	public ResponseEntity<APIResponse> handleMissingPathVariable(MissingPathVariableException e) {
		log.warn("Missing path variable: {}", e.getMessage());
		return build(HttpStatus.BAD_REQUEST, e.getMessage(), null);
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<APIResponse> handleDataIntegrity(DataIntegrityViolationException e) {
		log.error("Data integrity violation: {}", e.getMessage());
		return build(HttpStatus.CONFLICT, "Data integrity violation", null);
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<APIResponse> handleGenericException(Exception e) {
		log.error("Unexpected error: {}", e.getMessage(), e);
		return build(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong. Please try again later.", null);
	}

	private ResponseEntity<APIResponse> build(HttpStatus status, String message, Map<String, String> errors) {
		APIResponse response = APIResponse.builder()
				.status(status.value())
				.success(false)
				.message(message)
				.errors(errors)
				.timestamp(LocalDateTime.now())
				.build();
		return new ResponseEntity<>(response, status);
	}

}