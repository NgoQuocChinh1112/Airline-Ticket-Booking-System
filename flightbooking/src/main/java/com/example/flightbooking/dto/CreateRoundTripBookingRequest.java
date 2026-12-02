package com.example.flightbooking.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public class CreateRoundTripBookingRequest {

    @NotNull
    @Valid
    private CreateBookingRequest outbound;

    @NotNull
    @Valid
    private CreateBookingRequest returnLeg;

    private String voucherCode;

    public CreateBookingRequest getOutbound() { return outbound; }
    public void setOutbound(CreateBookingRequest outbound) { this.outbound = outbound; }
    public CreateBookingRequest getReturnLeg() { return returnLeg; }
    public void setReturnLeg(CreateBookingRequest returnLeg) { this.returnLeg = returnLeg; }
    public String getVoucherCode() { return voucherCode; }
    public void setVoucherCode(String voucherCode) { this.voucherCode = voucherCode; }
}