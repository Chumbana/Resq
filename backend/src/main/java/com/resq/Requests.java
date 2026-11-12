package com.resq;

import jakarta.validation.constraints.*;

/** The shapes of JSON the browser may send us (checked automatically). */
public class Requests {
    public record RegisterIn(@NotBlank @Size(min = 2) String name, @NotBlank @Email String email,
                             @NotBlank @Size(min = 6) String password, String role, String orgName) {}

    public record LoginIn(@NotBlank @Email String email, @NotBlank String password) {}

    public record NgoProfileIn(@NotBlank @Size(max = 120) String name,
                               @NotBlank @Size(max = 160) String orgName,
                               @Size(max = 40) String phone,
                               @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double lat,
                               @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double lon,
                               @Size(max = 255) String locationName) {}

    public record IncidentIn(@NotBlank(message = "Incident type is required")
                             @Pattern(regexp = "(?i)flood|cyclone|landslide|earthquake|fire",
                                     message = "type must be one of flood, cyclone, landslide, earthquake, fire")
                             String type,
                             String area, String description,
                             @DecimalMin(value = "-90.0", message = "latitude must be between -90 and 90")
                             @DecimalMax(value = "90.0", message = "latitude must be between -90 and 90") Double lat,
                             @DecimalMin(value = "-180.0", message = "longitude must be between -180 and 180")
                             @DecimalMax(value = "180.0", message = "longitude must be between -180 and 180") Double lon,
                             @Size(max = 255, message = "location_name must not exceed 255 characters")
                             String locationName,
                             @Min(value = 1, message = "people_affected must be at least 1")
                             @Max(value = 5000, message = "people_affected must not exceed 5000") int peopleAffected,
                             @Pattern(regexp = "(?i)low|medium|high",
                                     message = "urgency must be Low, Medium, or High") String urgency,
                             @DecimalMin(value = "0.0", message = "hazard_intensity must be between 0 and 10")
                             @DecimalMax(value = "10.0", message = "hazard_intensity must be between 0 and 10")
                             Double hazardIntensity,
                             Boolean roadBlocked) {}

    public record StatusIn(@NotBlank String status) {}

    public record ResourceIn(@NotBlank String name, @Min(1) int quantity) {}

    public record AlertIn(@NotBlank @Size(min = 3) String message, String targetArea, String messageKn,
                          String language, String alertType, String priority, String expiresAt,
                          Double targetLat, Double targetLon, Double targetRadiusKm) {}

    public record MergeIn(@NotNull Long primaryId, @NotEmpty java.util.List<Long> mergeIds, String reason) {}

    public record VerifyIn(String reason) {}

    public record SimulationIn(@NotBlank String name, @NotBlank String configJson) {}

    public record RoadHazardIn(@NotBlank String hazardType, String description, double lat, double lon,
                               @Size(max = 255) String locationName,
                               Double radiusKm, String source) {}
}
