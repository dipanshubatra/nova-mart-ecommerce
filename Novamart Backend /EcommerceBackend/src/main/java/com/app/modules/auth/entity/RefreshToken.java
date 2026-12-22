package com.app.modules.auth.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Data;

import java.util.Date;
@Entity
@Data
public class RefreshToken {

    @Id
    @GeneratedValue
    private Long id;

    private String token;

    private String email;

    private Date expiryDate;
}