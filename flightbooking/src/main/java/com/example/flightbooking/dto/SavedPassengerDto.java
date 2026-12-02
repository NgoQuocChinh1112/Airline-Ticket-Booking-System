package com.example.flightbooking.dto;

import java.util.UUID;

public class SavedPassengerDto {
    private UUID id;
    private String fullName;
    private String passportNumber;
    private String dob;
    private String passengerType;

    public SavedPassengerDto(UUID id, String fullName, String passportNumber, String dob, String passengerType) {
        this.id = id;
        this.fullName = fullName;
        this.passportNumber = passportNumber;
        this.dob = dob;
        this.passengerType = passengerType;
    }

    public UUID getId() {
        return id;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPassportNumber() {
        return passportNumber;
    }

    public String getDob() {
        return dob;
    }

    public String getPassengerType() {
        return passengerType;
    }
}