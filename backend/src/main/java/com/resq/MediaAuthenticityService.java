package com.resq;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

@Service
public class MediaAuthenticityService {
    private static final java.util.Set<String> ALLOWED_RESULTS =
        java.util.Set.of(
            "no_manipulation_detected",
            "possible_manipulation",
            "inconclusive"
        );

    private final String verifierUrl;
    private final RestClient client = RestClient.builder().build();

    public MediaAuthenticityService(
            @Value("${resq.media-verifier.url:}") String verifierUrl) {
        this.verifierUrl = verifierUrl;
    }

    public Map<String, Object> analyze(
            PrivateMediaStorageService.Stored file) {
        if (verifierUrl == null || verifierUrl.isBlank()) {
            return Map.of(
                "status", "inconclusive",
                "confidence", 0.0,
                "reason", "No media review model is configured; manual review is required."
            );
        }

        try {
            MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
            form.add("file", new ByteArrayResource(file.content()) {
                @Override
                public String getFilename() {
                    return "evidence";
                }
            });
            form.add("sha256", file.sha256());

            @SuppressWarnings("unchecked")
            Map<String, Object> response = client.post()
                .uri(verifierUrl)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve()
                .body(Map.class);

            if (response == null
                    || !ALLOWED_RESULTS.contains(
                        String.valueOf(response.get("status")))) {
                return Map.of(
                    "status", "inconclusive",
                    "confidence", 0.0,
                    "reason", "The verifier did not return a recognized result."
                );
            }

            return new LinkedHashMap<>(response);
        } catch (Exception error) {
            return Map.of(
                "status", "inconclusive",
                "confidence", 0.0,
                "reason", "The media verifier is unavailable; manual review is required."
            );
        }
    }
}