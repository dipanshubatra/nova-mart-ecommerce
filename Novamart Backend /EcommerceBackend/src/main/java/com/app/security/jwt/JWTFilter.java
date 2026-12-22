package com.app.security.jwt;

import java.io.IOException;

import com.auth0.jwt.interfaces.DecodedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.web.filter.OncePerRequestFilter;

import com.app.security.userdetails.UserDetailsServiceImpl;
import com.auth0.jwt.exceptions.JWTVerificationException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Service
public class JWTFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(JWTFilter.class);

	@Autowired
	private JWTUtil jwtUtil;

	@Autowired
	private UserDetailsServiceImpl userDetailsServiceImpl;

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {

		String authHeader = request.getHeader("Authorization");

		if (authHeader != null && !authHeader.isBlank() && authHeader.startsWith("Bearer ")) {
			String jwt = authHeader.substring(7);

			if (jwt.isBlank()) {
				log.warn("Empty JWT token received in Authorization header");
				response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Invalid JWT token in Bearer Header");
				return;
			}

			try {
				DecodedJWT decoded = jwtUtil.validateAccessToken(jwt);

				String tokenType = decoded.getClaim("type").asString();
				if (!"access".equals(tokenType)) {
					log.warn("Invalid token type '{}' used for API access", tokenType);
					response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Invalid token type");
					return;
				}

				String email = decoded.getSubject();
				log.debug("JWT validated successfully for user: {}", email);

				UserDetails userDetails = userDetailsServiceImpl.loadUserByUsername(email);

				UsernamePasswordAuthenticationToken authToken =
						new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());

				if (SecurityContextHolder.getContext().getAuthentication() == null) {
					SecurityContextHolder.getContext().setAuthentication(authToken);
					log.debug("Authentication set in SecurityContext for user: {}", email);
				}

			} catch (JWTVerificationException e) {
				log.warn("JWT verification failed: {}", e.getMessage());
				response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Invalid JWT");
				return;
			}
		}

		filterChain.doFilter(request, response);
	}
}