package com.app.common.config.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.ExternalDocumentation;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;

import java.util.List;

@Configuration
public class SwaggerConfig {
	
	@Bean
	public OpenAPI springShopOpenAPI() {
		return new OpenAPI()
			.info(new Info().title("E-Commerce Application")
				.description("Backend APIs for E-Commerce app")
				.version("v1.0.0")
				.contact(new Contact().name("Dipanshu batra").url("https://dipanshu-batra.vercel.app/").email("devbatra887@gmail.com"))
				.license(new License().name("License").url("/")))
			.externalDocs(new ExternalDocumentation().description("E-Commerce App Documentation")
				.url("https://ecommercebackend-2be7.onrender.com/swagger-ui/index.html"))
			.servers(List.of(
				new Server().url("https://ecommercebackend-2be7.onrender.com").description("Production Server"),
				new Server().url("http://localhost:8080").description("Local Development")
			))
			.components(new Components()
				.addSecuritySchemes("E-Commerce Application",
					new SecurityScheme()
						.type(SecurityScheme.Type.HTTP)
						.scheme("bearer")
						.bearerFormat("JWT")
						.name("E-Commerce Application")));
	}
	
}
