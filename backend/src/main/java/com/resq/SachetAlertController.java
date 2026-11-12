package com.resq;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/sachet")
public class SachetAlertController {
    private final Auth auth;
    private final SachetAlertService sachet;

    public SachetAlertController(Auth auth, SachetAlertService sachet) {
        this.auth = auth;
        this.sachet = sachet;
    }

    @PostMapping("/alerts/nearby")
    public Map<String, Object> nearbyAlerts(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody LocationRequest location) {
        auth.require(authorization);
        if (location == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Location is required");
        }
        return sachet.forLocation(location.latitude(), location.longitude());
    }

    public record LocationRequest(double latitude, double longitude) {}
}
