package com.example.flightbooking.controller;

import com.example.flightbooking.dto.PassengerDto;
import com.example.flightbooking.dto.SavedPassengerDto;
import com.example.flightbooking.entity.SavedPassenger;
import com.example.flightbooking.entity.User;
import com.example.flightbooking.exception.ApiException;
import com.example.flightbooking.repository.SavedPassengerRepository;
import com.example.flightbooking.repository.UserRepository;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/passengers/saved")
public class SavedPassengerController {

    private final SavedPassengerRepository savedPassengerRepository;
    private final UserRepository userRepository;

    public SavedPassengerController(SavedPassengerRepository savedPassengerRepository,
                                    UserRepository userRepository) {
        this.savedPassengerRepository = savedPassengerRepository;
        this.userRepository = userRepository;
    }

    @GetMapping
    public List<SavedPassengerDto> getSavedPassengers(Authentication auth) {
        UUID userId = UUID.fromString((String) auth.getPrincipal());
        return savedPassengerRepository.findByUserIdOrderByFullNameAsc(userId).stream()
                .map(sp -> new SavedPassengerDto(
                        sp.getId(),
                        sp.getFullName(),
                        sp.getPassportNumber(),
                        sp.getDob().toString(),
                        sp.getPassengerType()
                ))
                .toList();
    }

    @PostMapping
    public SavedPassengerDto savePassenger(Authentication auth, @Valid @RequestBody PassengerDto dto) {
        UUID userId = UUID.fromString((String) auth.getPrincipal());
        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy người dùng"));

        String cleanPassport = dto.getPassportNumber().trim().toUpperCase();
        SavedPassenger sp = savedPassengerRepository.findByUserIdAndPassportNumber(userId, cleanPassport)
                .orElseGet(SavedPassenger::new);

        sp.setUser(user);
        sp.setFullName(dto.getFullName().trim().toUpperCase());
        sp.setPassportNumber(cleanPassport);
        sp.setDob(LocalDate.parse(dto.getDob().trim()));
        sp = savedPassengerRepository.save(sp);

        return new SavedPassengerDto(
                sp.getId(),
                sp.getFullName(),
                sp.getPassportNumber(),
                sp.getDob().toString(),
                sp.getPassengerType()
        );
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> deleteSavedPassenger(Authentication auth, @PathVariable UUID id) {
        UUID userId = UUID.fromString((String) auth.getPrincipal());
        SavedPassenger sp = savedPassengerRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Không tìm thấy hành khách đã lưu"));
        if (!sp.getUser().getId().equals(userId)) {
            throw ApiException.unauthorized("Bạn không có quyền xóa bản ghi này");
        }
        savedPassengerRepository.delete(sp);
        return ResponseEntity.noContent().build();
    }
}