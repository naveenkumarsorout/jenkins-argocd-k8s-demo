package com.demo.inventory;

import com.demo.inventory.model.Vehicle;
import com.demo.inventory.repository.VehicleRepository;
import com.demo.inventory.service.InventoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private VehicleRepository vehicleRepository;

    @InjectMocks
    private InventoryService inventoryService;

    private Vehicle vehicle;

    @BeforeEach
    void setUp() {
        vehicle = new Vehicle(1L, "Toyota Camry", "XSE V6", 10);
        vehicle.setId(1L);
    }

    @Test
    void getAllVehicles_returnsAll() {
        when(vehicleRepository.findAll()).thenReturn(List.of(vehicle));
        List<Vehicle> result = inventoryService.getAllVehicles();
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getModel()).isEqualTo("Toyota Camry");
    }

    @Test
    void getVehicleById_existing_returnsVehicle() {
        when(vehicleRepository.findById(1L)).thenReturn(Optional.of(vehicle));
        Vehicle result = inventoryService.getVehicleById(1L);
        assertThat(result.getVariant()).isEqualTo("XSE V6");
    }

    @Test
    void getVehicleById_missing_throwsNotFound() {
        when(vehicleRepository.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> inventoryService.getVehicleById(99L))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void createVehicle_savesAndReturns() {
        when(vehicleRepository.save(vehicle)).thenReturn(vehicle);
        Vehicle result = inventoryService.createVehicle(vehicle);
        assertThat(result.getStock()).isEqualTo(10);
        verify(vehicleRepository, times(1)).save(vehicle);
    }

    @Test
    void createVehicle_nullStock_defaultsToZero() {
        Vehicle v = new Vehicle(1L, "Tesla Model Y", "Standard", null);
        when(vehicleRepository.save(v)).thenReturn(v);
        inventoryService.createVehicle(v);
        assertThat(v.getStock()).isEqualTo(0);
    }

    @Test
    void getVehiclesByDealer_returnsFiltered() {
        when(vehicleRepository.findByDealerId(1L)).thenReturn(List.of(vehicle));
        List<Vehicle> result = inventoryService.getVehiclesByDealer(1L);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getDealerId()).isEqualTo(1L);
    }

    @Test
    void getAvailableInventory_returnsInStock() {
        when(vehicleRepository.findByStockGreaterThan(0)).thenReturn(List.of(vehicle));
        List<Vehicle> result = inventoryService.getAvailableInventory();
        assertThat(result).allMatch(v -> v.getStock() > 0);
    }
}
