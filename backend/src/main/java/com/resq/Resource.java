package com.resq;

import jakarta.persistence.*;

/** Table: resources (NGO stock) */
@Entity
@Table(name = "resources")
public class Resource {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    public Long ngoId;
    public String name;          // medical_kits, food_kits, clothing_kits, ambulances
    public int available;
    public int allocated;
}
