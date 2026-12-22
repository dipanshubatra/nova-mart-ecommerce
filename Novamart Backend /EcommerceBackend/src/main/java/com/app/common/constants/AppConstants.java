package com.app.common.constants;

public class AppConstants {
	
	public static final String PAGE_NUMBER = "0";
	public static final String PAGE_SIZE = "8";
	public static final String SORT_CATEGORIES_BY = "categoryId";
	public static final String SORT_PRODUCTS_BY = "productId";
	public static final String SORT_USERS_BY = "userId";
	public static final String SORT_ORDERS_BY = "totalAmount";
	public static final String SORT_DIR = "asc";
	public static final Long ADMIN_ID = 101L;
	public static final Long USER_ID = 102L;
	public static final long JWT_TOKEN_VALIDITY = 5 * 60 * 60;
	public static final String[] PUBLIC_URLS = {
			"/v3/api-docs/**",
			"/swagger-ui/**",
			"/api/resend-otp",
			"/api/forgot-password",
			"/api/reset-password",
			"/api/register",
			"/api/login",
			"/api/refresh",
			"/api/verify-email",
			"/api/verification-status",
			"/api/verify-otp",
			"/api/logout",
			"/api/public/**",

			"/images/**",
			"/oauth2/**",
			"/login/oauth2/**",
			"/health",
	};
	public static final String[] USER_URLS = {};
	public static final String[] ADMIN_URLS = { "/api/admin/**" };
	
}
