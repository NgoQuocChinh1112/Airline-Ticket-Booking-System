package com.example.flightbooking.service;

import com.example.flightbooking.entity.Voucher;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.repository.VoucherRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class VoucherService {

    private final VoucherRepository voucherRepository;

    public VoucherService(VoucherRepository voucherRepository) {
        this.voucherRepository = voucherRepository;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> previewVoucher(String rawCode, BigDecimal orderAmount) {
        Voucher voucher = validateUsableVoucher(rawCode, orderAmount);
        BigDecimal discount = computeDiscount(voucher, orderAmount);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", voucher.getCode());
        result.put("description", voucher.getDescription());
        result.put("discountAmount", discount);
        result.put("finalAmount", orderAmount.subtract(discount).max(BigDecimal.ZERO));
        return result;
    }

    @Transactional
    public BigDecimal applyAndConsumeVoucher(String rawCode, BigDecimal orderAmount) {
        if (rawCode == null || rawCode.isBlank()) {
            return BigDecimal.ZERO;
        }
        Voucher voucher = validateUsableVoucher(rawCode, orderAmount);
        BigDecimal discount = computeDiscount(voucher, orderAmount);
        voucher.setUsedCount(voucher.getUsedCount() + 1);
        voucherRepository.save(voucher);
        return discount;
    }

    private Voucher validateUsableVoucher(String rawCode, BigDecimal orderAmount) {
        if (rawCode == null || rawCode.isBlank()) {
            throw ApiException.badRequest("Vui lòng nhập mã giảm giá");
        }
        Voucher v = voucherRepository.findByCodeIgnoreCase(rawCode.trim())
                .orElseThrow(() -> ApiException.notFound("Mã giảm giá không tồn tại: " + rawCode.toUpperCase()));

        if (!v.isActive()) {
            throw ApiException.badRequest("Mã giảm giá này đã tạm ngưng áp dụng");
        }
        if (v.getExpiresAt().isBefore(Instant.now())) {
            throw ApiException.badRequest("Mã giảm giá đã hết hạn sử dụng");
        }
        if (v.getUsedCount() >= v.getUsageLimit()) {
            throw ApiException.badRequest("Mã giảm giá đã hết lượt sử dụng");
        }
        if (v.getMinOrderAmount() != null && orderAmount.compareTo(v.getMinOrderAmount()) < 0) {
            throw ApiException.badRequest("Đơn hàng tối thiểu " + v.getMinOrderAmount().toBigInteger() + "đ để dùng mã này");
        }
        return v;
    }

    private BigDecimal computeDiscount(Voucher v, BigDecimal orderAmount) {
        BigDecimal discount;
        if ("PERCENT".equalsIgnoreCase(v.getDiscountType())) {
            discount = orderAmount.multiply(v.getDiscountValue())
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
            if (v.getMaxDiscountAmount() != null && discount.compareTo(v.getMaxDiscountAmount()) > 0) {
                discount = v.getMaxDiscountAmount();
            }
        } else {
            discount = v.getDiscountValue();
        }
        return discount.min(orderAmount).max(BigDecimal.ZERO);
    }
}