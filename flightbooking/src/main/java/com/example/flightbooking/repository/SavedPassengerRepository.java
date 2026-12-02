// SavedPassengerRepository.java
package com.example.flightbooking.repository;

import com.example.flightbooking.entity.SavedPassenger;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SavedPassengerRepository extends JpaRepository<SavedPassenger, UUID> {
    List<SavedPassenger> findByUserIdOrderByFullNameAsc(UUID userId);
    Optional<SavedPassenger> findByUserIdAndPassportNumber(UUID userId, String passportNumber);
}