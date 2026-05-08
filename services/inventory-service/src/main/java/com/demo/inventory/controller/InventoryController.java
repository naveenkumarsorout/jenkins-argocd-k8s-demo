package com.demo.inventory.controller;

import com.demo.inventory.model.Vehicle;
import com.demo.inventory.service.InventoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping
    public ResponseEntity<List<Vehicle>> getAllInventory(
            @RequestParam(required = false) Long dealerId,
            @RequestParam(required = false, defaultValue = "false") boolean availableOnly) {
        if (dealerId != null) {
            return ResponseEntity.ok(inventoryService.getVehiclesByDealer(dealerId));
        }
        if (availableOnly) {
            return ResponseEntity.ok(inventoryService.getAvailableInventory());
        }
        return ResponseEntity.ok(inventoryService.getAllVehicles());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Vehicle> getVehicleById(@PathVariable Long id) {
        return ResponseEntity.ok(inventoryService.getVehicleById(id));
    }

    @PostMapping
    public ResponseEntity<Vehicle> createVehicle(@Valid @RequestBody Vehicle vehicle) {
        Vehicle created = inventoryService.createVehicle(vehicle);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
