package com.example.flightbooking.dto;

public class AuthResponse {
    private String accessToken;
    private String userId;
    private String email;
    private String fullName;
    private String role;

    public AuthResponse(String accessToken, String userId, String email, String fullName, String role) {
        this.accessToken = accessToken;
        this.userId = userId;
        this.email = email;
        this.fullName = fullName;
        this.role = role;
    }

    public String getAccessToken() { return accessToken; }
    public String getUserId() { return userId; }
    public String getEmail() { return email; }
    public String getFullName() { return fullName; }
    public String getRole() { return role; }
}