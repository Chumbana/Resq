package com.resq;

import jakarta.persistence.*;

/** Table: users */
@Entity
@Table(name = "users")
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public String name;
    @Column(unique = true)
    public String email;
    public String passwordHash;
    public String role;          // "user" | "ngo" | "admin"
    public String orgName;       // NGOs only
    public String phone;
    public Double lat;           // NGO base location
    public Double lon;
    @Column(name = "location_name", length = 255)
    public String locationName;
}
