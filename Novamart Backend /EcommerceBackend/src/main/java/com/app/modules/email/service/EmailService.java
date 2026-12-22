package com.app.modules.email.service;

import com.app.modules.order.dto.OrderDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.http.*;
import org.springframework.web.client.RestTemplate;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    @Value("${brevo.api.key}")
    private String apiKey;

    @Value("${app.mail.admin}")
    private String adminEmail;

    @Value("${app.base-url}")
    private String baseUrl;

    @Value("${app.mail.sender}")
    private String senderEmail;

    private final RestTemplate restTemplate = new RestTemplate();
    private final SpringTemplateEngine templateEngine;

    public EmailService(SpringTemplateEngine templateEngine) {
        this.templateEngine = templateEngine;
    }

    private void sendEmail(String toEmail, String subject, String htmlContent) {
        String url = "https://api.brevo.com/v3/smtp/email";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("api-key", apiKey);

        // Escape HTML content for JSON payload to prevent parsing errors
        String escapedHtml = htmlContent
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", "\\n")
                .replace("\t", "\\t");

        String body = "{"
                + "\"sender\":{\"name\":\"Nova Mart\",\"email\":\"" + senderEmail + "\"},"
                + "\"to\":[{\"email\":\"" + toEmail + "\"}],"
                + "\"subject\":\"" + subject + "\","
                + "\"htmlContent\":\"" + escapedHtml + "\""
                + "}";

        HttpEntity<String> entity = new HttpEntity<>(body, headers);
        try {
            restTemplate.postForEntity(url, entity, String.class);
            log.info("Email sent to={} subject={}", toEmail, subject);
        } catch (Exception e) {
            log.error("Email failed to={} subject={} error={}", toEmail, subject, e.getMessage());
        }
    }


    @Async
    public void sendVerificationEmail(String toEmail, String token, String otp) {
        Context context = new Context();
        context.setVariable("otp", otp);
        context.setVariable("verificationLink", baseUrl + "/verify-email?token=" + token);

        String html = templateEngine.process("email/verification", context);
        sendEmail(toEmail, "Verify your Email - Nova Mart", html);
    }

    @Async
    public void sendPasswordResetOtp(String toEmail, String otp) {
        Context context = new Context();
        context.setVariable("otp", otp);

        String html = templateEngine.process("email/password-reset", context);
        sendEmail(toEmail, "Password Reset OTP - Nova Mart", html);
    }

    @Async
    public void sendOrderConfirmationEmail(String toEmail, OrderDTO order) {
        Context context = new Context();
        context.setVariable("order", order);

        String html = templateEngine.process("email/order-confirmation", context);
        sendEmail(toEmail, "Order Confirmed #" + order.getOrderId() + " - Nova Mart", html);
    }

    @Async
    public void sendDailyReportEmail(double revenue, long orders, long newUsers, long cancelled, LocalDate date) {
        Context context = new Context();
        context.setVariable("revenue", revenue);
        context.setVariable("orders", orders);
        context.setVariable("newUsers", newUsers);
        context.setVariable("cancelled", cancelled);
        context.setVariable("date", date);

        String html = templateEngine.process("email/daily-report", context);
        sendEmail(adminEmail, "Daily Report — " + date + " | Nova Mart", html);
    }
}