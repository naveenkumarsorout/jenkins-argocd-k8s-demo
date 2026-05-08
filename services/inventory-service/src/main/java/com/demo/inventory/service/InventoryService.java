package com.demo.inventory.service;

import com.demo.inventory.model.Vehicle;
import com.demo.inventory.repository.VehicleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class InventoryService {

    private final VehicleRepository vehicleRepository;

    public InventoryService(VehicleRepository vehicleRepository) {
        this.vehicleRepository = vehicleRepository;
    }

    public List<Vehicle> getAllVehicles() {
        return vehicleRepository.findAll();
    }

    public Vehicle getVehicleById(Long id) {
        return vehicleRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Vehicle not found with id: " + id));
    }

    public Vehicle createVehicle(Vehicle vehicle) {
        if (vehicle.getStock() == null) {
            vehicle.setStock(0);
        }
        return vehicleRepository.save(vehicle);
    }

    public List<Vehicle> getVehiclesByDealer(Long dealerId) {
        return vehicleRepository.findByDealerId(dealerId);
    }

    public List<Vehicle> getAvailableInventory() {
        return vehicleRepository.findByStockGreaterThan(0);
    }
}
