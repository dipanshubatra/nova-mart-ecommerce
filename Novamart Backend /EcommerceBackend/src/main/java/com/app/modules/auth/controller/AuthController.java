package com.app.modules.auth.controller;

import java.util.*;

import com.app.modules.auth.entity.RefreshToken;
import com.app.modules.auth.dto.JWTAuthRequest;
import com.app.modules.auth.dto.JWTAuthResponse;
import com.app.modules.auth.redis.OtpData;
import com.app.modules.auth.repository.RefreshTokenRepo;
import com.app.modules.auth.service.TokenStoreService;
import com.app.modules.user.repository.UserRepo;
import com.app.modules.email.service.EmailService;
import com.app.modules.user.service.UserService;
import com.app.security.ratelimit.RateLimitService;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletRequest;
import org.modelmapper.ModelMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import com.app.modules.user.entity.User;
import com.app.modules.user.dto.UserDTO;
import com.app.security.jwt.JWTUtil;
import com.app.common.exceptions.APIException;
import com.app.common.exceptions.ResourceNotFoundException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "E-Commerce Application")
@Tag(name = "Authentication", description = "Registration, login, email verification and password reset APIs")
public class AuthController {

	private static final Logger log = LoggerFactory.getLogger(AuthController.class);

	private final UserService userService;
	private final JWTUtil jwtUtil;
	private final ModelMapper modelMapper;
	private final AuthenticationManager authenticationManager;
	private final PasswordEncoder passwordEncoder;
	private final EmailService emailService;
	private final UserRepo userRepo;
	private final RefreshTokenRepo refreshTokenRepo;
	private final RateLimitService rateLimitService;
	private final TokenStoreService tokenStore;

	public AuthController(UserService userService, JWTUtil jwtUtil, ModelMapper modelMapper,
						  EmailService emailService, AuthenticationManager authenticationManager,
						  PasswordEncoder passwordEncoder, UserRepo userRepo,
						  RefreshTokenRepo refreshTokenRepo, RateLimitService rateLimitService,
						  TokenStoreService tokenStore) {
		this.userService = userService;
		this.jwtUtil = jwtUtil;
		this.modelMapper = modelMapper;
		this.emailService = emailService;
		this.authenticationManager = authenticationManager;
		this.passwordEncoder = passwordEncoder;
		this.userRepo = userRepo;
		this.refreshTokenRepo = refreshTokenRepo;
		this.rateLimitService = rateLimitService;
		this.tokenStore = tokenStore;
	}

	@GetMapping("/verify-email")
	@Transactional
	@Operation(summary = "Verify email via link", description = "Validates the verification link sent to the user's email after registration")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Email verified successfully"),
			@ApiResponse(responseCode = "400", description = "Token expired or invalid"),
			@ApiResponse(responseCode = "404", description = "User not found")
	})
	public ResponseEntity<?> verifyEmail(@RequestParam String token) {
		log.info("Email verification attempt with token: {}", token);

		String email = tokenStore.getEmailByLinkToken(token)
				.orElseThrow(() -> {
					log.warn("Email verification failed - invalid or expired token");
					return new APIException("Invalid or expired verification token");
				});

		User user = userRepo.findByEmail(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));

		user.setEmailVerified(true);
		userRepo.save(user);
		tokenStore.deleteVerificationOtp(email);

		log.info("Email verified successfully for user: {}", email);
		return ResponseEntity.ok("Email verified successfully! You can now login.");
	}

	@Transactional
	@PostMapping("/register")
	@Operation(summary = "Register a new user", description = "Creates a new account and sends a verification email with OTP and link")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Registration successful, verification email sent"),
			@ApiResponse(responseCode = "409", description = "Email already registered"),
			@ApiResponse(responseCode = "429", description = "Too many registration attempts")
	})
	public ResponseEntity<?> registerHandler(@Valid @RequestBody UserDTO user,
											 HttpServletRequest httpRequest) {
		log.info("Registration attempt for email: {}", user.getEmail());

		Bucket bucket = rateLimitService.resolveRegisterBucket(getClientIp(httpRequest));
		if (!bucket.tryConsume(1)) {
			log.warn("Rate limit exceeded for registration from IP: {}", getClientIp(httpRequest));
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.body("Too many registration attempts. Please wait.");
		}

		Optional<User> existingUser = userRepo.findByEmail(user.getEmail());
		if (existingUser.isPresent()) {
			// Allow re-registration by deleting unverified accounts
			if (!existingUser.get().isEmailVerified()) {
				log.info("Re-registration attempt for unverified email: {}", user.getEmail());
				tokenStore.deleteVerificationOtp(user.getEmail());
				userRepo.delete(existingUser.get());
				userRepo.flush();
			} else {
				log.warn("Registration attempt for already registered email: {}", user.getEmail());
				return ResponseEntity.status(HttpStatus.CONFLICT)
						.body("Email already registered. Please login.");
			}
		}

		user.setPassword(passwordEncoder.encode(user.getPassword()));
		UserDTO savedUser = userService.registerUser(user);
		String email = savedUser.getEmail();

		OtpData otpData = tokenStore.createVerificationOtp(email);
		emailService.sendVerificationEmail(email, otpData.getToken(), otpData.getOtp());

		log.info("User registered successfully, verification email sent to: {}", email);

		Map<String, String> response = new HashMap<>();
		response.put("message", "Registration successful! Please verify your email via OTP or verification link.");
		return ResponseEntity.ok(response);
	}

	@PostMapping("/login")
	@Operation(summary = "User login", description = "Authenticates the user and returns an access token and refresh token")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Login successful, tokens returned"),
			@ApiResponse(responseCode = "401", description = "Invalid credentials"),
			@ApiResponse(responseCode = "403", description = "Email not verified"),
			@ApiResponse(responseCode = "429", description = "Rate limit exceeded")
	})
	public ResponseEntity<?> login(@Valid @RequestBody JWTAuthRequest request,
								   HttpServletRequest httpRequest) {
		log.info("Login attempt for user: {}", request.getUsername());

		Bucket bucket = rateLimitService.resolveLoginBucket(getClientIp(httpRequest));
		if (!bucket.tryConsume(1)) {
			log.warn("Rate limit exceeded for login from IP: {}", getClientIp(httpRequest));
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.body("Too many login attempts. Please wait.");
		}

		authenticationManager.authenticate(
				new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword())
		);

		String email = request.getUsername();
		User user = userRepo.findByEmailWithRoles(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));

		if (!user.isEmailVerified()) {
			log.warn("Login blocked - email not verified for user: {}", email);
			return ResponseEntity.status(HttpStatus.FORBIDDEN)
					.body("Email not verified. Please verify your email first.");
		}

		String accessToken = jwtUtil.generateAccessToken(email);
		String refreshToken = jwtUtil.generateRefreshToken(email);

		refreshTokenRepo.deleteByEmail(email);

		RefreshToken entity = new RefreshToken();
		entity.setToken(refreshToken);
		entity.setEmail(email);
		entity.setExpiryDate(new Date(System.currentTimeMillis() + 1000L * 60 * 60 * 24 * 7));
		refreshTokenRepo.save(entity);

		log.info("User logged in successfully: {}", email);

		JWTAuthResponse response = new JWTAuthResponse();
		response.setAccessToken(accessToken);
		response.setRefreshToken(refreshToken);
		response.setUser(modelMapper.map(user, UserDTO.class));

		return ResponseEntity.ok(response);
	}

	@Transactional
	@PostMapping("/refresh")
	@Operation(summary = "Refresh access token", description = "Issues a new access and refresh token pair using a valid refresh token")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "New tokens returned"),
			@ApiResponse(responseCode = "401", description = "Refresh token invalid or expired")
	})
	public ResponseEntity<?> refresh(@RequestBody Map<String, String> body,
									 HttpServletRequest httpRequest) {
		log.debug("Token refresh request received");

		Bucket bucket = rateLimitService.resolveResendOtpBuckket(getClientIp(httpRequest));
		if (!bucket.tryConsume(1)) {
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.body("Too many requests. Please wait.");
		}

		String refreshToken = body.get("refreshToken");
		DecodedJWT jwt = jwtUtil.validateRefreshToken(refreshToken);

		String type = jwt.getClaim("type").asString();
		if (!"refresh".equals(type)) {
			log.warn("Token refresh failed - invalid token type: {}", type);
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Invalid token type");
		}

		RefreshToken storedToken = refreshTokenRepo.findByToken(refreshToken)
				.orElseThrow(() -> {
					log.warn("Token refresh failed - token not found in DB");
					return new APIException("Refresh token not found or already used");
				});

		if (storedToken.getExpiryDate().before(new Date())) {
			log.warn("Token refresh failed - token expired for email: {}", storedToken.getEmail());
			refreshTokenRepo.delete(storedToken);
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Refresh token expired");
		}

		String email = jwt.getSubject();
		refreshTokenRepo.delete(storedToken);

		String newAccessToken = jwtUtil.generateAccessToken(email);
		String newRefreshToken = jwtUtil.generateRefreshToken(email);

		RefreshToken newEntity = new RefreshToken();
		newEntity.setToken(newRefreshToken);
		newEntity.setEmail(email);
		newEntity.setExpiryDate(new Date(System.currentTimeMillis() + 1000L * 60 * 60 * 24 * 7));
		refreshTokenRepo.save(newEntity);

		log.info("Tokens refreshed successfully for user: {}", email);

		Map<String, String> response = new HashMap<>();
		response.put("accessToken", newAccessToken);
		response.put("refreshToken", newRefreshToken);

		return ResponseEntity.ok(response);
	}

	@PostMapping("/logout")
	@Operation(summary = "Logout user", description = "Invalidates the provided refresh token")
	@ApiResponse(responseCode = "200", description = "Logged out successfully")
	public ResponseEntity<?> logout(@RequestBody Map<String, String> body) {
		refreshTokenRepo.deleteByToken(body.get("refreshToken"));
		log.info("User logged out, refresh token invalidated");
		return ResponseEntity.ok("Logged out");
	}

	@PostMapping("/resend-otp")
	@Transactional
	@Operation(summary = "Resend verification OTP", description = "Sends a new OTP to the email address; enforces a 3-minute cooldown between requests")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "OTP resent successfully"),
			@ApiResponse(responseCode = "400", description = "Email is already verified"),
			@ApiResponse(responseCode = "429", description = "Cooldown period has not elapsed")
	})
	public ResponseEntity<?> resendOtp(@RequestBody Map<String, String> body) {
		String email = body.get("email");
		log.info("OTP resend requested for email: {}", email);

		if (tokenStore.isResendCoolingDown(email)) {
			long secs = tokenStore.resendCooldownRemainingSecs(email);
			log.warn("OTP resend rate limit hit for email: {}, wait {}s", email, secs);
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.body("Please wait " + secs + " seconds before requesting again.");
		}

		User user = userRepo.findByEmail(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));

		if (user.isEmailVerified()) {
			log.warn("OTP resend attempted for already verified email: {}", email);
			return ResponseEntity.badRequest().body("Email already verified");
		}

		tokenStore.deleteVerificationOtp(email);
		OtpData otpData = tokenStore.createVerificationOtp(email);
		otpData.setLastResentAt(System.currentTimeMillis());
		tokenStore.saveVerificationOtp(email, otpData);

		emailService.sendVerificationEmail(email, otpData.getToken(), otpData.getOtp());

		log.info("OTP resent successfully to: {}", email);
		return ResponseEntity.ok("OTP resent successfully! Please check your email.");
	}

	@PostMapping("/verify-otp")
	@Transactional
	@Operation(summary = "Verify email via OTP", description = "Validates the OTP entered by the user; account is locked after 5 failed attempts")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Email verified successfully"),
			@ApiResponse(responseCode = "400", description = "Invalid or expired OTP"),
			@ApiResponse(responseCode = "429", description = "Maximum attempts exceeded")
	})
	public ResponseEntity<?> verifyOtp(@RequestBody Map<String, String> body) {
		String email = body.get("email");
		log.info("OTP verification attempt for email: {}", email);

		OtpData otpData = tokenStore.getVerificationOtp(email)
				.orElseThrow(() -> new APIException("No verification request found for this email"));

		if (otpData.getAttemptCount() >= 5) {
			log.warn("OTP verification blocked - max attempts reached for email: {}", email);
			tokenStore.deleteVerificationOtp(email);
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.body("Too many wrong attempts. Please register again.");
		}

		if (!otpData.getOtp().equals(body.get("otp"))) {
			otpData.setAttemptCount(otpData.getAttemptCount() + 1);
			tokenStore.saveVerificationOtp(email, otpData);
			int remaining = 5 - otpData.getAttemptCount();
			log.warn("Invalid OTP attempt for email: {}, {} attempts remaining", email, remaining);
			return ResponseEntity.status(HttpStatus.BAD_REQUEST)
					.body("Invalid OTP. " + remaining + " attempts remaining.");
		}

		User user = userRepo.findByEmail(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));

		user.setEmailVerified(true);
		userRepo.save(user);
		tokenStore.deleteVerificationOtp(email);

		log.info("OTP verified successfully, email activated for: {}", email);
		return ResponseEntity.ok("Email verified successfully! You can now login.");
	}

	@PostMapping("/forgot-password")
	@Operation(summary = "Request a password reset OTP", description = "Sends a password reset OTP to the registered email address")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "OTP sent"),
			@ApiResponse(responseCode = "429", description = "Rate limit exceeded")
	})
	public ResponseEntity<?> forgotPassword(@RequestBody Map<String, String> body,
											HttpServletRequest httpRequest) {
		String email = body.get("email");
		log.info("Password reset requested for email: {}", email);

		Bucket bucket = rateLimitService.resolveForgotBucket(getClientIp(httpRequest));
		if (!bucket.tryConsume(1)) {
			log.warn("Rate limit exceeded for forgot-password from IP: {}", getClientIp(httpRequest));
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.body("Too many requests. Please wait 10 minutes.");
		}

		userRepo.findByEmail(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));

		OtpData otpData = tokenStore.createResetOtp(email);
		emailService.sendPasswordResetOtp(email, otpData.getOtp());

		log.info("Password reset OTP sent to: {}", email);
		return ResponseEntity.ok("If this email is registered, a reset OTP has been sent.");
	}

	@PostMapping("/reset-password")
	@Transactional
	@Operation(summary = "Reset password using OTP", description = "Verifies the OTP and updates the password; invalidates all existing refresh tokens")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Password reset successfully"),
			@ApiResponse(responseCode = "400", description = "Invalid or expired OTP"),
			@ApiResponse(responseCode = "429", description = "Maximum attempts exceeded")
	})
	public ResponseEntity<?> resetPassword(@RequestBody Map<String, String> body) {
		String email = body.get("email");
		log.info("Password reset attempt for email: {}", email);

		OtpData resetOtp = tokenStore.getResetOtp(email)
				.orElseThrow(() -> new APIException("No password reset request found for this email"));

		if (resetOtp.getAttemptCount() >= 5) {
			log.warn("Password reset blocked - max attempts reached for email: {}", email);
			tokenStore.deleteResetOtp(email);
			return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
					.body("Too many wrong attempts. Please request a new OTP.");
		}

		if (!resetOtp.getOtp().equals(body.get("otp"))) {
			resetOtp.setAttemptCount(resetOtp.getAttemptCount() + 1);
			tokenStore.saveResetOtp(email, resetOtp);
			int remaining = 5 - resetOtp.getAttemptCount();
			log.warn("Invalid OTP for password reset - email: {}, {} attempts remaining", email, remaining);
			return ResponseEntity.status(HttpStatus.BAD_REQUEST)
					.body("Invalid OTP. " + remaining + " attempts remaining.");
		}

		User user = userRepo.findByEmail(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));

		user.setPassword(passwordEncoder.encode(body.get("newPassword")));
		userRepo.save(user);

		tokenStore.deleteResetOtp(email);
		refreshTokenRepo.deleteByEmail(email);

		log.info("Password reset successfully for user: {}", email);
		return ResponseEntity.ok("Password reset successfully! Please login with your new password.");
	}

	@GetMapping("/verification-status")
	@Operation(summary = "Check email verification status", description = "Returns whether the given email address has been verified")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Verification status returned"),
			@ApiResponse(responseCode = "404", description = "User not found")
	})
	public ResponseEntity<?> getVerificationStatus(@RequestParam String email) {
		log.debug("Verification status check for email: {}", email);

		User user = userRepo.findByEmail(email)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", email));

		Map<String, Object> response = new HashMap<>();
		response.put("email", email);
		response.put("verified", user.isEmailVerified());

		return ResponseEntity.ok(response);
	}

	private String getClientIp(HttpServletRequest request) {
		String forwarded = request.getHeader("X-Forwarded-For");
		if (forwarded != null && !forwarded.isBlank()) {
			return forwarded.split(",")[0].trim();
		}
		return request.getRemoteAddr();
	}
}