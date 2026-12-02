package com.example.flightbooking.repository;

import com.example.flightbooking.entity.Voucher;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VoucherRepository extends JpaRepository<Voucher, UUID> {
    Optional<Voucher> findByCodeIgnoreCase(String code);
    List<Voucher> findAllByOrderByExpiresAtDesc();
}