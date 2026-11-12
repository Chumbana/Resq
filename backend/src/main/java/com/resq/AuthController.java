package com.resq;

import jakarta.validation.Valid;
import java.util.*;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class AuthController {
    private final UserRepo users;
    private final TokenRepo tokens;
    private final ResourceRepo resources;
    private final Auth auth;
    private final Dto dto;
    private final Random random = new Random();

    public AuthController(UserRepo users, TokenRepo tokens, ResourceRepo resources, Auth auth, Dto dto) {
        this.users = users;
        this.tokens = tokens;
        this.resources = resources;
        this.auth = auth;
        this.dto = dto;
    }

    @PostMapping("/auth/register")
    public Map<String, Object> register(@Valid @RequestBody Requests.RegisterIn in) {
        String role = in.role() == null ? "user" : in.role();
        if (!role.equals("user") && !role.equals("ngo"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be user or ngo");
        String email = in.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByEmail(email).isPresent())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This email is already registered");
        User u = new User();
        u.name = in.name();
        u.email = email;
        u.passwordHash = auth.hash(in.password());
        u.role = role;
        if (role.equals("ngo")) {                       // put the NGO near Kolkata + give starter stock
            u.orgName = in.orgName();
            u.lat = 22.57 + (random.nextDouble() - 0.5) * 0.4;
            u.lon = 88.36 + (random.nextDouble() - 0.5) * 0.4;
        }
        u = users.save(u);
        if (role.equals("ngo")) {
            for (String name : List.of("medical_kits", "food_kits", "clothing_kits", "ambulances")) {
                Resource r = new Resource();
                r.ngoId = u.id;
                r.name = name;
                r.available = name.equals("ambulances") ? 3 : 50;
                resources.save(r);
            }
        }
        return session(u);
    }

    @PostMapping("/auth/login")
    public Map<String, Object> login(@Valid @RequestBody Requests.LoginIn in) {
        User u = users.findByEmail(in.email().trim().toLowerCase(Locale.ROOT)).orElse(null);
        if (u == null || !auth.verify(in.password(), u.passwordHash))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Wrong email or password");
        return session(u);
    }

    @GetMapping("/me")
    public Map<String, Object> me(@RequestHeader(value = "Authorization", required = false) String h) {
        return dto.user(auth.require(h));
    }

    @PutMapping("/me/profile")
    public Map<String, Object> updateNgoProfile(@RequestHeader(value = "Authorization", required = false) String h,
                                                @Valid @RequestBody Requests.NgoProfileIn in) {
        User user = auth.require(h, "ngo");
        user.name = in.name().trim();
        user.orgName = in.orgName().trim();
        user.phone = in.phone() == null || in.phone().isBlank() ? null : in.phone().trim();
        user.lat = in.lat();
        user.lon = in.lon();
        user.locationName = in.locationName() == null || in.locationName().isBlank()
                ? user.locationName
                : in.locationName().trim();
        return dto.user(users.save(user));
    }

    private Map<String, Object> session(User u) {
        Token t = new Token();
        t.token = auth.newToken();
        t.userId = u.id;
        tokens.save(t);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", t.token);
        m.put("user", dto.user(u));
        return m;
    }
}
