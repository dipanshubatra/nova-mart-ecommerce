package com.app.security.userdetails;

import java.util.Optional;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.app.common.config.UserInfoConfig;
import com.app.modules.user.entity.User;
import com.app.common.exceptions.ResourceNotFoundException;
import com.app.modules.user.repository.UserRepo;

@Service
public class UserDetailsServiceImpl implements UserDetailsService {

	private final UserRepo userRepo;

	public UserDetailsServiceImpl(UserRepo userRepo) {

		this.userRepo = userRepo;
	}
	@Override
	public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
		Optional<User> user = userRepo.findByEmailWithRoles(username);
		return user.map(UserInfoConfig::new)
				.orElseThrow(() -> new ResourceNotFoundException("User", "email", username));
	}
}