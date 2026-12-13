package com.example.hrms.registration.controller;

import com.example.hrms.registration.domain.RegistrationOtp.Channel;
import com.example.hrms.registration.dto.CompanyRegistrationRequest;
import com.example.hrms.registration.dto.RegistrationResponse;
import com.example.hrms.registration.dto.TrialOtpDtos.SendRequest;
import com.example.hrms.registration.dto.TrialOtpDtos.TrialRegisterRequest;
import com.example.hrms.registration.dto.TrialOtpDtos.VerifyRequest;
import com.example.hrms.registration.service.CompanyRegistrationService;
import com.example.hrms.registration.service.TrialOtpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Public REST Controller for company self-registration.
 * These endpoints are accessible without authentication.
 * 
 * Endpoints:
 * - POST /api/public/register - Create new company registration
 * - GET /api/public/activate/{token} - Activate company
 * - POST /api/public/resend-activation - Resend activation email
 */
@RestController
@RequestMapping("/api/public")
@RequiredArgsConstructor
@Slf4j
public class PublicRegistrationController {

    private final CompanyRegistrationService registrationService;
    private final TrialOtpService trialOtpService;

    /**
     * Send OTP for free-trial signup (PHONE or EMAIL).
     */
    @PostMapping("/trial/otp/send")
    public ResponseEntity<?> sendTrialOtp(@Valid @RequestBody SendRequest request) {
        try {
            Channel channel = Channel.valueOf(request.getChannel().trim().toUpperCase());
            String dest = channel == Channel.PHONE ? request.getPhone() : request.getEmail();
            // For PHONE, optional email mirrors OTP when MSG91/Firebase SMS is unavailable
            String mirrorEmail = channel == Channel.PHONE ? request.getEmail() : null;
            return ResponseEntity.ok(trialOtpService.sendOtp(channel, dest, mirrorEmail));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        } catch (Exception e) {
            log.error("OTP send failed", e);
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * Verify OTP for free-trial signup.
     */
    @PostMapping("/trial/otp/verify")
    public ResponseEntity<?> verifyTrialOtp(@Valid @RequestBody VerifyRequest request) {
        try {
            Channel channel = Channel.valueOf(request.getChannel().trim().toUpperCase());
            String dest = channel == Channel.PHONE ? request.getPhone() : request.getEmail();
            return ResponseEntity.ok(trialOtpService.verifyOtp(channel, dest, request.getOtp()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * Minimal trial registration: verified phone + email only.
     * Auto-assigns company name; activation email sent next.
     */
    @PostMapping("/trial/register")
    public ResponseEntity<RegistrationResponse> registerTrial(
            @Valid @RequestBody TrialRegisterRequest request,
            HttpServletRequest httpRequest) {
        log.info("📝 Minimal trial registration for email={}", request.getEmail());
        try {
            RegistrationResponse response = registrationService.registerTrialMinimal(
                    request, getClientIp(httpRequest), httpRequest.getHeader("User-Agent"));
            return response.isSuccess() ? ResponseEntity.ok(response) : ResponseEntity.badRequest().body(response);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(RegistrationResponse.error(e.getMessage()));
        }
    }

    /**
     * Register a new company.
     * Creates a pending registration and sends activation email.
     */
    @PostMapping("/register")
    public ResponseEntity<RegistrationResponse> registerCompany(
            @Valid @RequestBody CompanyRegistrationRequest request,
            HttpServletRequest httpRequest) {
        
        String ipAddress = getClientIp(httpRequest);
        String userAgent = httpRequest.getHeader("User-Agent");
        
        log.info("📝 New company registration: {} ({})", request.getCompanyName(), request.getEmail());
        
        RegistrationResponse response = registrationService.registerCompany(request, ipAddress, userAgent);
        
        if (response.isSuccess()) {
            return ResponseEntity.ok(response);
        } else {
            return ResponseEntity.badRequest().body(response);
        }
    }

    /**
     * Activate company registration.
     * Creates Tenant and Admin User from pending registration.
     */
    @GetMapping("/activate/{token}")
    public ResponseEntity<RegistrationResponse> activateCompany(@PathVariable String token) {
        log.info("🔓 Activation attempt with token: {}...", token.substring(0, Math.min(8, token.length())));
        
        try {
            RegistrationResponse response = registrationService.activateCompany(token);
            
            if (response.isSuccess()) {
                return ResponseEntity.ok(response);
            } else {
                return ResponseEntity.badRequest().body(response);
            }
        } catch (Exception e) {
            log.error("❌ Activation failed with exception: {}", e.getMessage(), e);
            // Return a proper JSON error response instead of letting Spring return HTML error page
            RegistrationResponse errorResponse = RegistrationResponse.error(
                "Activation failed due to an internal error. Please contact support or try registering again."
            );
            return ResponseEntity.status(500).body(errorResponse);
        }
    }

    /**
     * Resend activation email for pending registration.
     */
    @PostMapping("/resend-activation")
    public ResponseEntity<RegistrationResponse> resendActivation(@RequestParam String email) {
        log.info("📧 Resend activation requested for: {}", email);
        
        RegistrationResponse response = registrationService.resendActivation(email);
        
        if (response.isSuccess()) {
            return ResponseEntity.ok(response);
        } else {
            return ResponseEntity.badRequest().body(response);
        }
    }

    /**
     * Check if email is available for registration
     */
    @GetMapping("/check-email")
    public ResponseEntity<?> checkEmail(@RequestParam String email) {
        // This would need to be implemented in the service
        return ResponseEntity.ok().build();
    }

    /**
     * Get client IP address, considering proxy headers
     */
    private String getClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isEmpty()) {
            return xForwardedFor.split(",")[0].trim();
        }
        
        String xRealIp = request.getHeader("X-Real-IP");
        if (xRealIp != null && !xRealIp.isEmpty()) {
            return xRealIp;
        }
        
        return request.getRemoteAddr();
    }
}
