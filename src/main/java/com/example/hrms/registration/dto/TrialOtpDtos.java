package com.example.hrms.registration.dto;

import jakarta.validation.constraints.NotBlank;

public final class TrialOtpDtos {
    private TrialOtpDtos() {}

    public static class SendRequest {
        @NotBlank
        private String channel; // PHONE | EMAIL
        private String phone;
        private String email;

        public String getChannel() { return channel; }
        public void setChannel(String channel) { this.channel = channel; }
        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
    }

    public static class VerifyRequest {
        @NotBlank
        private String channel;
        private String phone;
        private String email;
        @NotBlank
        private String otp;

        public String getChannel() { return channel; }
        public void setChannel(String channel) { this.channel = channel; }
        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getOtp() { return otp; }
        public void setOtp(String otp) { this.otp = otp; }
    }

    public static class TrialRegisterRequest {
        @NotBlank
        private String phone;
        @NotBlank
        private String email;
        /** Firebase phone Auth ID token (preferred — same flow as Prop Intel). */
        private String firebaseIdToken;
        /** Legacy MSG91 phone verification token (optional if firebaseIdToken set). */
        private String phoneToken;
        @NotBlank
        private String emailToken;

        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getFirebaseIdToken() { return firebaseIdToken; }
        public void setFirebaseIdToken(String firebaseIdToken) { this.firebaseIdToken = firebaseIdToken; }
        public String getPhoneToken() { return phoneToken; }
        public void setPhoneToken(String phoneToken) { this.phoneToken = phoneToken; }
        public String getEmailToken() { return emailToken; }
        public void setEmailToken(String emailToken) { this.emailToken = emailToken; }
    }
}
