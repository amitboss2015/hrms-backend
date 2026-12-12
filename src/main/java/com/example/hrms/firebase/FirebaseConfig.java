package com.example.hrms.firebase;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

@Configuration
public class FirebaseConfig {

    private static final Logger log = LoggerFactory.getLogger(FirebaseConfig.class);

    private final FirebaseProperties properties;

    public FirebaseConfig(FirebaseProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void init() {
        if (!properties.isEnabled()) {
            log.warn("Firebase is disabled (firebase.enabled=false)");
            return;
        }
        if (!properties.hasCredentials()) {
            log.info("Firebase Admin credentials not set — will verify ID tokens via Identity Toolkit web API key");
            return;
        }
        try {
            if (!FirebaseApp.getApps().isEmpty()) {
                return;
            }
            GoogleCredentials credentials = loadCredentials();
            FirebaseOptions.Builder builder = FirebaseOptions.builder().setCredentials(credentials);
            if (properties.getProjectId() != null && !properties.getProjectId().isBlank()) {
                builder.setProjectId(properties.getProjectId().trim());
            }
            FirebaseApp.initializeApp(builder.build());
            log.info("Firebase Admin SDK initialized for project {}", properties.getProjectId());
        } catch (Exception ex) {
            log.error("Failed to initialize Firebase Admin SDK: {}", ex.getMessage(), ex);
        }
    }

    private GoogleCredentials loadCredentials() throws Exception {
        if (properties.getCredentialsJson() != null && !properties.getCredentialsJson().isBlank()) {
            byte[] bytes = properties.getCredentialsJson().trim().getBytes(StandardCharsets.UTF_8);
            try (InputStream in = new ByteArrayInputStream(bytes)) {
                return GoogleCredentials.fromStream(in);
            }
        }
        Path path = Path.of(properties.getCredentialsPath().trim());
        if (!Files.isReadable(path)) {
            throw new IllegalStateException("Firebase credentials file not readable: " + path.toAbsolutePath());
        }
        try (InputStream in = new FileInputStream(path.toFile())) {
            return GoogleCredentials.fromStream(in);
        }
    }
}
