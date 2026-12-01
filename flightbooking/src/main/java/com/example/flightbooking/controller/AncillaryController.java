package com.example.flightbooking.controller;

import com.example.flightbooking.entity.AncillaryItem;
import com.example.flightbooking.repository.AncillaryItemRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/ancillaries")
public class AncillaryController {

    private final AncillaryItemRepository ancillaryItemRepository;

    public AncillaryController(AncillaryItemRepository ancillaryItemRepository) {
        this.ancillaryItemRepository = ancillaryItemRepository;
    }

    @GetMapping
    public List<AncillaryItem> getActiveAncillaries() {
        return ancillaryItemRepository.findByActiveTrueOrderByPriceAsc();
    }
}