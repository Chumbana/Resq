package com.resq;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RegionSubscriptionIn(
    @NotBlank @Size(max = 120) String regionLabel,
    @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
    @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
    @NotNull @DecimalMin("1.0") @DecimalMax("200.0") Double radiusKm,
    @jakarta.validation.constraints.Size(max = 255) String locationName
) {}