package com.example.hrms.firebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

@Service
public class FirebaseTokenService {

    private static final Logger log = LoggerFactory.getLogger(FirebaseTokenService.class);

    private final FirebaseProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public FirebaseTokenService(FirebaseProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public record VerifiedPhoneUser(String uid, String phoneE164) {}

    /**
     * Verify Firebase ID token from phone OTP and return uid + phone_number.
     */
    public VerifiedPhoneUser verifyPhoneIdToken(String idToken) {
        if (!properties.isEnabled()) {
            throw new IllegalStateException("Firebase auth is disabled");
        }
        if (idToken == null || idToken.isBlank()) {
            throw new IllegalArgumentException("Firebase ID token is required");
        }

        if (!FirebaseApp.getApps().isEmpty()) {
            return verifyWithAdminSdk(idToken.trim());
        }
        if (properties.hasWebApiKey()) {
            return verifyWithIdentityToolkit(idToken.trim());
        }
        throw new IllegalStateException(
                "Firebase is not configured. Set FIREBASE_CREDENTIALS_JSON/PATH or FIREBASE_WEB_API_KEY.");
    }

    private VerifiedPhoneUser verifyWithAdminSdk(String idToken) {
        try {
            FirebaseToken decoded = FirebaseAuth.getInstance().verifyIdToken(idToken);
            String uid = decoded.getUid();
            Object phoneClaim = decoded.getClaims().get("phone_number");
            String phone = phoneClaim == null ? null : phoneClaim.toString().trim();
            if (phone == null || phone.isBlank()) {
                throw new IllegalArgumentException("Firebase token has no verified phone number");
            }
            return new VerifiedPhoneUser(uid, phone);
        } catch (FirebaseAuthException ex) {
            throw new IllegalArgumentException("Invalid Firebase ID token: " + ex.getMessage());
        }
    }

    /**
     * Fallback when Admin SDK credentials are not present (same web API key as Prop Intel frontend).
     */
    @SuppressWarnings("unchecked")
    private VerifiedPhoneUser verifyWithIdentityToolkit(String idToken) {
        try {
            String url = "https://identitytoolkit.googleapis.com/v1/accounts:lookup?key="
                    + properties.getWebApiKey().trim();
            String body = objectMapper.writeValueAsString(Map.of("idToken", idToken));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                log.warn("Identity Toolkit lookup failed status={} body={}", response.statusCode(), response.body());
                throw new IllegalArgumentException("Invalid or expired Firebase ID token");
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode users = root.get("users");
            if (users == null || !users.isArray() || users.isEmpty()) {
                throw new IllegalArgumentException("Firebase token did not resolve to a user");
            }
            JsonNode user = users.get(0);
            String uid = text(user, "localId");
            String phone = text(user, "phoneNumber");
            if (uid == null || uid.isBlank()) {
                throw new IllegalArgumentException("Firebase token has no uid");
            }
            if (phone == null || phone.isBlank()) {
                throw new IllegalArgumentException("Firebase token has no verified phone number");
            }
            return new VerifiedPhoneUser(uid, phone);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("Firebase Identity Toolkit verify failed: {}", e.getMessage());
            throw new IllegalArgumentException("Could not verify Firebase ID token");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }
}
