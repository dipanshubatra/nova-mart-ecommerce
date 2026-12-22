package com.app.security.jwt;

import java.util.Date;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.interfaces.JWTVerifier;

@Component
public class JWTUtil {

	@Value("${jwt_secret}")
	private String secret;

	private static final String ISSUER = "Event Scheduler";

	public String validateAccessTokenAndRetrieveSubject(String token) throws JWTVerificationException{
		JWTVerifier verifier = JWT.require(Algorithm.HMAC256(secret))
				.withIssuer(ISSUER)
				.withClaim("type","access")
				.build();
		DecodedJWT jwt = verifier.verify(token);
		return jwt.getSubject();
	}

	public String validateRefreshTokenAndRetrieveSubject(String token) throws JWTVerificationException {
		JWTVerifier verifier = JWT.require(Algorithm.HMAC256(secret))
				.withIssuer(ISSUER)
				.withClaim("type","refresh")
				.build();
		DecodedJWT jwt = verifier.verify(token);
		return jwt.getSubject();
	}

	public DecodedJWT validateAccessToken(String token)throws JWTVerificationException{
		JWTVerifier verifier = JWT.require(Algorithm.HMAC256(secret))
				.withIssuer(ISSUER)
				.withClaim("type","access")
				.build();
		return verifier.verify(token);
	}
	public DecodedJWT validateRefreshToken(String token)throws JWTVerificationException{
		JWTVerifier verifier = JWT.require(Algorithm.HMAC256(secret))
				.withIssuer(ISSUER)
				.withClaim("type","refresh")
				.build();
		return verifier.verify(token);
	}
	public String generateAccessToken(String email) {

		return JWT.create()
				.withSubject(email)
				.withIssuedAt(new Date())
				.withExpiresAt(new Date(System.currentTimeMillis() + 1000 * 60 * 15))
				.withIssuer(ISSUER)
				.withClaim("type", "access")
				.sign(Algorithm.HMAC256(secret));
	}
	public String generateRefreshToken(String email) {

		return JWT.create()
				.withSubject(email)
				.withIssuedAt(new Date())
				.withExpiresAt(
						new Date(System.currentTimeMillis() + 1000L * 60 * 60 * 24 * 7))
				.withIssuer(ISSUER)
				.withClaim("type", "refresh")
				.sign(Algorithm.HMAC256(secret));
	}

}