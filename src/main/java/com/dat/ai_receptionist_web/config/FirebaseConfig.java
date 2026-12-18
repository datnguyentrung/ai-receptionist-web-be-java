package com.dat.ai_receptionist_web.config;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;

@Configuration
@ConditionalOnProperty(name = "firebase.enabled", havingValue = "true")
public class FirebaseConfig {

    @Value("${firebase.config-base64:}")
    private String base64Config;

    @Bean
    public FirebaseApp firebaseApp(@Value("${firebase.connect-timeout-ms:5000}") int connectTimeout,
                                   @Value("${firebase.read-timeout-ms:10000}") int readTimeout,
                                   @Value("${firebase.write-timeout-ms:5000}") int writeTimeout) throws IOException {
        if (!FirebaseApp.getApps().isEmpty()) {
            return FirebaseApp.getInstance();
        }

        try (InputStream serviceAccount = openServiceAccount()) {
            FirebaseOptions options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.fromStream(serviceAccount))
                    .setConnectTimeout(connectTimeout)
                    .setReadTimeout(readTimeout)
                    .setWriteTimeout(writeTimeout)
                    .build();

            return FirebaseApp.initializeApp(options);
        }
    }

    @Bean
    public FirebaseMessaging firebaseMessaging(FirebaseApp firebaseApp) {
        return FirebaseMessaging.getInstance(firebaseApp);
    }

    private InputStream openServiceAccount() throws IOException {
        if (base64Config != null && !base64Config.isBlank()) {
            byte[] decodedBytes = Base64.getDecoder().decode(base64Config.trim());
            return new java.io.ByteArrayInputStream(decodedBytes);
        }

        ClassPathResource resource = new ClassPathResource("serviceAccountKey.json");
        return resource.getInputStream();
    }
}
