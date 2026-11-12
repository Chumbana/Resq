package com.resq;

import jakarta.persistence.*;
import java.time.Instant;

/** Table: tokens (login sessions) */
@Entity
@Table(name = "tokens")
public class Token {
    @Id
    public String token;
    public Long userId;
    public Instant createdAt = Instant.now();
}
