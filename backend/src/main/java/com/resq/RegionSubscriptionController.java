package com.resq;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/me/alert-regions")
public class RegionSubscriptionController {
    private final Auth auth;
    private final RegionSubscriptionRepo subscriptions;

    public RegionSubscriptionController(
            Auth auth,
            RegionSubscriptionRepo subscriptions) {
        this.auth = auth;
        this.subscriptions = subscriptions;
    }

    @GetMapping
    public List<Map<String, Object>> list(
            @RequestHeader(value = "Authorization", required = false) String header) {
        User user = auth.require(header, "user", "ngo");

        return subscriptions.findByUserIdOrderByCreatedAtDesc(user.id)
            .stream()
            .map(this::view)
            .toList();
    }

    @PostMapping
    public Map<String, Object> create(
            @RequestHeader(value = "Authorization", required = false) String header,
            @Valid @RequestBody RegionSubscriptionIn input) {
        User user = auth.require(header, "user", "ngo");
        String label = input.regionLabel().trim();

        if (subscriptions.existsByUserIdAndRegionLabelIgnoreCase(user.id, label)) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "A region with this name is already saved"
            );
        }

        RegionSubscription row = new RegionSubscription();
        row.userId = user.id;
        row.regionLabel = label;
        row.latitude = input.latitude();
        row.longitude = input.longitude();
        row.locationName = input.locationName() == null || input.locationName().isBlank()
                ? label
                : input.locationName().trim();
        row.radiusKm = input.radiusKm();

        return view(subscriptions.save(row));
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(
            @RequestHeader(value = "Authorization", required = false) String header,
            @PathVariable Long id) {
        User user = auth.require(header, "user", "ngo");

        RegionSubscription row = subscriptions
            .findByIdAndUserId(id, user.id)
            .orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "Region not found"
            ));

        subscriptions.delete(row);
        return Map.of("deleted", true);
    }

    private Map<String, Object> view(RegionSubscription row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", row.id);
        result.put("region_label", row.regionLabel);
        result.put("location_name", row.locationName);
        result.put("latitude", row.latitude);
        result.put("longitude", row.longitude);
        result.put("radius_km", row.radiusKm);
        result.put("created_at", row.createdAt.toString());
        return result;
    }
}