package com.example.hrms.registration.service;

import com.example.hrms.registration.domain.RegistrationOtp;
import com.example.hrms.registration.domain.RegistrationOtp.Channel;
import com.example.hrms.registration.repo.RegistrationOtpRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class TrialOtpService {

    private final RegistrationOtpRepository otpRepo;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final Msg91SmsClient msg91SmsClient;
    private final SecureRandom random = new SecureRandom();

    @Value("${app.trial.otp-ttl-minutes:10}")
    private int otpTtlMinutes;

    @Value("${app.trial.dev-expose-otp:false}")
    private boolean devExposeOtp;

    @Value("${app.trial.expose-otp-on-mail-failure:false}")
    private boolean exposeOtpOnMailFailure;

    @Transactional
    public Map<String, Object> sendOtp(Channel channel, String destination) {
        return sendOtp(channel, destination, null);
    }

    /**
     * @param mirrorEmail optional inbox for PHONE OTP when SMS gateway is unavailable
     *                    (Firebase captcha fallback path).
     */
    @Transactional
    public Map<String, Object> sendOtp(Channel channel, String destination, String mirrorEmail) {
        String dest = normalize(channel, destination);
        String otp = String.format("%06d", random.nextInt(1_000_000));

        otpRepo.deleteByChannelAndDestination(channel, dest);

        RegistrationOtp row = new RegistrationOtp();
        row.setChannel(channel);
        row.setDestination(dest);
        row.setOtpHash(passwordEncoder.encode(otp));
        row.setExpiresAt(Instant.now().plus(otpTtlMinutes, ChronoUnit.MINUTES));
        row.setCreatedAt(Instant.now());
        otpRepo.save(row);

        boolean smsSent = false;
        boolean emailed = false;
        String mailFailure = null;
        if (channel == Channel.EMAIL) {
            try {
                emailService.sendOtpEmail(dest, otp);
                emailed = true;
            } catch (Exception ex) {
                mailFailure = ex.getMessage();
                log.error("EMAIL OTP delivery failed for {}: {}", dest, mailFailure);
            }
        } else {
            smsSent = msg91SmsClient.sendOtp(dest, otp);
            if (!smsSent) {
                log.warn("SMS OTP not sent (MSG91 unavailable). Phone ****{}",
                        dest.substring(Math.max(0, dest.length() - 4)));
                if (mirrorEmail != null && !mirrorEmail.isBlank()) {
                    String email = normalizeEmail(mirrorEmail);
                    try {
                        emailService.sendOtpEmail(email, otp);
                        emailed = true;
                    } catch (Exception ex) {
                        mailFailure = ex.getMessage();
                        log.error("PHONE OTP email-mirror failed for {}: {}", email, mailFailure);
                    }
                }
            }
        }
        if (mailFailure != null && !emailed && !smsSent && !devExposeOtp && !exposeOtpOnMailFailure) {
            throw new IllegalStateException("Failed to send OTP email");
        }

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("channel", channel.name());
        result.put("destination", mask(channel, dest));
        result.put("expiresInMinutes", otpTtlMinutes);
        if (channel == Channel.EMAIL) {
            result.put("message", "OTP sent to your email");
        } else if (smsSent) {
            result.put("message", "OTP sent to your mobile");
        } else if (emailed) {
            result.put("message", "SMS unavailable — we emailed the mobile verification code to " + mask(Channel.EMAIL, normalizeEmail(mirrorEmail)));
            result.put("deliveredVia", "EMAIL");
        } else {
            result.put("message", "OTP generated. Configure MSG91 for SMS, or provide email for delivery.");
        }
        boolean exposeOtp = devExposeOtp || (exposeOtpOnMailFailure && !emailed && !smsSent);
        if (exposeOtp) {
            result.put("devOtp", otp);
            if (!emailed && !smsSent) {
                result.put("message", (result.get("message") != null ? result.get("message") + " " : "")
                        + "Email/SMS delivery unavailable — use on-screen code.");
                result.put("deliveryFailed", true);
            }
        }
        result.put("smsConfigured", msg91SmsClient.isConfigured());
        result.put("smsSent", smsSent);
        result.put("emailed", emailed);
        return result;
    }

    @Transactional
    public Map<String, Object> verifyOtp(Channel channel, String destination, String otp) {
        String dest = normalize(channel, destination);
        RegistrationOtp row = otpRepo.findTopByChannelAndDestinationOrderByCreatedAtDesc(channel, dest)
                .orElseThrow(() -> new IllegalArgumentException("No OTP found. Please request a new one."));

        if (row.getExpiresAt().isBefore(Instant.now())) {
            throw new IllegalArgumentException("OTP expired. Please request a new one.");
        }
        if (row.getAttemptCount() >= 5) {
            throw new IllegalArgumentException("Too many attempts. Please request a new OTP.");
        }
        row.setAttemptCount(row.getAttemptCount() + 1);
        if (!passwordEncoder.matches(otp.trim(), row.getOtpHash())) {
            otpRepo.save(row);
            throw new IllegalArgumentException("Invalid OTP");
        }

        String token = UUID.randomUUID().toString().replace("-", "");
        row.setVerified(true);
        row.setVerifiedToken(token);
        otpRepo.save(row);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("verifiedToken", token);
        result.put("channel", channel.name());
        result.put("message", channel.name() + " verified");
        return result;
    }

    @Transactional(readOnly = true)
    public void assertVerifiedToken(Channel channel, String destination, String token) {
        String dest = normalize(channel, destination);
        RegistrationOtp row = otpRepo.findByVerifiedTokenAndVerifiedTrue(token)
                .orElseThrow(() -> new IllegalArgumentException("Please verify " + channel.name().toLowerCase() + " first"));
        if (row.getChannel() != channel || !row.getDestination().equals(dest)) {
            throw new IllegalArgumentException("Verification token does not match " + channel.name().toLowerCase());
        }
        if (row.getExpiresAt().isBefore(Instant.now())) {
            throw new IllegalArgumentException("Verification expired. Please verify again.");
        }
    }

    public static String normalizePhone(String phone) {
        String digits = phone == null ? "" : phone.replaceAll("\\D", "");
        if (digits.length() == 12 && digits.startsWith("91")) {
            digits = digits.substring(2);
        }
        if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        if (digits.length() != 10) {
            throw new IllegalArgumentException("Enter a valid 10-digit Indian mobile number");
        }
        if (!digits.matches("[6-9]\\d{9}")) {
            throw new IllegalArgumentException("Enter a valid Indian mobile number");
        }
        return digits;
    }

    public static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        String e = email.trim().toLowerCase();
        if (!e.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new IllegalArgumentException("Enter a valid email address");
        }
        return e;
    }

    private String normalize(Channel channel, String destination) {
        return channel == Channel.PHONE ? normalizePhone(destination) : normalizeEmail(destination);
    }

    private String mask(Channel channel, String dest) {
        if (channel == Channel.PHONE) {
            return "******" + dest.substring(6);
        }
        int at = dest.indexOf('@');
        if (at <= 1) return "***" + dest.substring(at);
        return dest.charAt(0) + "***" + dest.substring(at);
    }
}
