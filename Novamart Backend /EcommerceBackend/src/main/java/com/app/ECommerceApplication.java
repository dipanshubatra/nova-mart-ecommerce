package com.app;

import java.util.List;

import org.modelmapper.ModelMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;

import com.app.common.constants.AppConstants;
import com.app.modules.user.entity.Role;
import com.app.modules.user.repository.RoleRepo;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableAsync
@SpringBootApplication
@EnableScheduling
@SecurityScheme(name = "E-Commerce Application", scheme = "bearer", type = SecuritySchemeType.HTTP, in = SecuritySchemeIn.HEADER)
public class ECommerceApplication implements CommandLineRunner {



    @Autowired
    private RoleRepo roleRepo;
    
    public static void main(String[] args) {
        SpringApplication.run(ECommerceApplication.class, args);
    }

    @Bean
    public ModelMapper modelMapper() {
        return new ModelMapper();
    }

    @Override
    public void run(String... args) throws Exception {
        // Initialize default roles (ADMIN and USER) on application startup if they don't exist
        try {
            if(roleRepo.count() == 0) {
                Role adminRole = new Role();
                adminRole.setRoleId(AppConstants.ADMIN_ID);
                adminRole.setRoleName("ADMIN");

                Role userRole = new Role();
                userRole.setRoleId(AppConstants.USER_ID);
                userRole.setRoleName("USER");

                List<Role> roles = List.of(adminRole, userRole);

                List<Role> savedRoles = roleRepo.saveAll(roles);

                savedRoles.forEach(System.out::println);
            }
            else {
                System.out.println("Roles already exist");
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

}
