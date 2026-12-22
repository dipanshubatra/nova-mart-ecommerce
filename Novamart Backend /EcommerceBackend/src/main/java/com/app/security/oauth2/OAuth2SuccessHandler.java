package com.app.security.oauth2;

import com.app.modules.auth.entity.RefreshToken;
import com.app.modules.auth.repository.RefreshTokenRepo;
import com.app.modules.cart.entity.Cart;
import com.app.modules.cart.repository.CartRepo;
import com.app.modules.user.entity.Role;
import com.app.modules.user.entity.User;
import com.app.modules.user.repository.RoleRepo;
import com.app.modules.user.repository.UserRepo;
import com.app.security.jwt.JWTUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Component
public class OAuth2SuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private static final Logger log = LoggerFactory.getLogger(OAuth2SuccessHandler.class);

    private final UserRepo userRepo;
    private final RoleRepo roleRepo;
    private final JWTUtil jwtUtil;
    private final RefreshTokenRepo refreshTokenRepo;
    private final CartRepo cartRepo;

    @Value("${app.oauth2.redirect-uri}")
    private String redirectUri;

    public OAuth2SuccessHandler(UserRepo userRepo, RoleRepo roleRepo,
                                JWTUtil jwtUtil, RefreshTokenRepo refreshTokenRepo,
                                CartRepo cartRepo) {
        this.userRepo = userRepo;
        this.roleRepo = roleRepo;
        this.jwtUtil = jwtUtil;
        this.refreshTokenRepo = refreshTokenRepo;
        this.cartRepo = cartRepo;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {

        OAuth2User oAuth2User = (OAuth2User) authentication.getPrincipal();
        String email = oAuth2User.getAttribute("email");

        log.info("OAuth2 authentication success for email: {}", email);

        String firstName = oAuth2User.getAttribute("given_name");
        String lastName = oAuth2User.getAttribute("family_name");

        boolean isNewUser = userRepo.findByEmail(email).isEmpty();

        User user = userRepo.findByEmail(email).orElseGet(() -> {
            log.info("New OAuth2 user registration for email: {}", email);

            User newUser = new User();
            newUser.setEmail(email);
            String cleanFirstName = (firstName != null)
                    ? firstName.replaceAll("[^a-zA-Z ]", "").trim() : "";
            String cleanLastName = (lastName != null)
                    ? lastName.replaceAll("[^a-zA-Z ]", "").trim() : "";
            newUser.setFirstName(cleanFirstName);
            newUser.setLastName(cleanLastName);
            newUser.setEmailVerified(true);
            newUser.setPassword(UUID.randomUUID().toString());

            Role userRole = roleRepo.findById(102L)
                    .orElseThrow(() -> new RuntimeException("USER role not found"));
            Set<Role> roles = new HashSet<>();
            roles.add(userRole);
            newUser.setRoles(roles);
            User savedUser = userRepo.save(newUser);
            newUser.setRoles(roles);
            Cart cart = new Cart();
            cart.setUser(savedUser);
            cart.setTotalPrice(0.0);
            cartRepo.save(cart);

            log.info("New OAuth2 user created with cart - email: {}", email);
            return savedUser;
        });

        if (!isNewUser && !user.isEmailVerified()) {
            log.info("Marking email as verified via OAuth2 for existing user: {}", email);
            user.setEmailVerified(true);
            userRepo.save(user);
        }

        String accessToken = jwtUtil.generateAccessToken(email);
        String refreshToken = jwtUtil.generateRefreshToken(email);

        refreshTokenRepo.deleteByEmail(email);

        RefreshToken entity = new RefreshToken();
        entity.setToken(refreshToken);
        entity.setEmail(email);
        entity.setExpiryDate(new Date(System.currentTimeMillis() + 1000L * 60 * 60 * 24 * 7));
        refreshTokenRepo.save(entity);

        log.info("OAuth2 login complete, redirecting user: {}", email);

        String url = redirectUri
                + "?accessToken=" + URLEncoder.encode(accessToken, StandardCharsets.UTF_8)
                + "&refreshToken=" + URLEncoder.encode(refreshToken, StandardCharsets.UTF_8);

        getRedirectStrategy().sendRedirect(request, response, url);
    }
}