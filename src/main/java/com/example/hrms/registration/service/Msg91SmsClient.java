package com.example.hrms.registration.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Lightweight MSG91 SMS OTP sender (same provider as Property Intel).
 * Enable with MSG91_ENABLED=true and MSG91_AUTH_TOKEN.
 */
@Component
@Slf4j
public class Msg91SmsClient {

    @Value("${MSG91_ENABLED:false}")
    private boolean enabled;

    @Value("${MSG91_AUTH_TOKEN:}")
    private String authToken;

    @Value("${MSG91_SENDER_ID:CHRHMS}")
    private String senderId;

    @Value("${MSG91_OTP_TEMPLATE_ID:}")
    private String templateId;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public boolean isConfigured() {
        return enabled && authToken != null && !authToken.isBlank();
    }

    public boolean sendOtp(String tenDigitPhone, String otp) {
        if (!isConfigured()) {
            return false;
        }
        try {
            String mobile = "91" + tenDigitPhone;
            String message = "Your ChandraHR verification code is " + otp + ". Valid for 10 minutes.";
            String url;
            if (templateId != null && !templateId.isBlank()) {
                // Flow API
                String body = "{\"template_id\":\"" + templateId + "\",\"recipients\":[{\"mobiles\":\""
                        + mobile + "\",\"OTP\":\"" + otp + "\"}]}";
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create("https://control.msg91.com/api/v5/flow/"))
                        .timeout(Duration.ofSeconds(15))
                        .header("authkey", authToken)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                log.info("MSG91 flow status={} body={}", resp.statusCode(), truncate(resp.body()));
                return resp.statusCode() >= 200 && resp.statusCode() < 300;
            }
            // sendhttp fallback
            url = "https://api.msg91.com/api/sendhttp.php?authkey="
                    + URLEncoder.encode(authToken, StandardCharsets.UTF_8)
                    + "&mobiles=" + mobile
                    + "&message=" + URLEncoder.encode(message, StandardCharsets.UTF_8)
                    + "&sender=" + URLEncoder.encode(senderId, StandardCharsets.UTF_8)
                    + "&route=4";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            log.info("MSG91 sendhttp status={} body={}", resp.statusCode(), truncate(resp.body()));
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception e) {
            log.error("MSG91 SMS failed: {}", e.getMessage());
            return false;
        }
    }

    private String truncate(String s) {
        if (s == null) return "";
        return s.length() > 200 ? s.substring(0, 200) : s;
    }
}
