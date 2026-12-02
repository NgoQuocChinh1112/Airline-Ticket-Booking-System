package com.example.flightbooking.controller;

import com.example.flightbooking.service.VoucherService;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/vouchers")
public class VoucherController {

    private final VoucherService voucherService;

    public VoucherController(VoucherService voucherService) {
        this.voucherService = voucherService;
    }

    @GetMapping("/validate")
    public Map<String, Object> validateVoucher(
            @RequestParam String code,
            @RequestParam BigDecimal orderAmount) {
        return voucherService.previewVoucher(code, orderAmount);
    }
}