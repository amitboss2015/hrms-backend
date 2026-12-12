package com.example.hrms.firebase;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "firebase")
public class FirebaseProperties {

    private boolean enabled = true;
    private String projectId = "";
    private String webApiKey = "";
    private String credentialsPath = "";
    private String credentialsJson = "";

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getProjectId() { return projectId; }
    public void setProjectId(String projectId) { this.projectId = projectId; }
    public String getWebApiKey() { return webApiKey; }
    public void setWebApiKey(String webApiKey) { this.webApiKey = webApiKey; }
    public String getCredentialsPath() { return credentialsPath; }
    public void setCredentialsPath(String credentialsPath) { this.credentialsPath = credentialsPath; }
    public String getCredentialsJson() { return credentialsJson; }
    public void setCredentialsJson(String credentialsJson) { this.credentialsJson = credentialsJson; }

    public boolean hasCredentials() {
        return (credentialsJson != null && !credentialsJson.isBlank())
                || (credentialsPath != null && !credentialsPath.isBlank());
    }

    public boolean hasWebApiKey() {
        return webApiKey != null && !webApiKey.isBlank();
    }
}
