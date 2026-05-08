package com.demo.dealer.controller;

import com.demo.dealer.model.Dealer;
import com.demo.dealer.service.DealerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/dealers")
public class DealerController {

    private final DealerService dealerService;

    public DealerController(DealerService dealerService) {
        this.dealerService = dealerService;
    }

    @GetMapping
    public ResponseEntity<List<Dealer>> getAllDealers(
            @RequestParam(required = false) String region) {
        if (region != null && !region.isBlank()) {
            return ResponseEntity.ok(dealerService.getDealersByRegion(region));
        }
        return ResponseEntity.ok(dealerService.getAllDealers());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Dealer> getDealerById(@PathVariable Long id) {
        return ResponseEntity.ok(dealerService.getDealerById(id));
    }

    @PostMapping
    public ResponseEntity<Dealer> createDealer(@Valid @RequestBody Dealer dealer) {
        Dealer created = dealerService.createDealer(dealer);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
