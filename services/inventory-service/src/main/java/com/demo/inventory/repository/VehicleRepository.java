package com.demo.inventory.repository;

import com.demo.inventory.model.Vehicle;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface VehicleRepository extends JpaRepository<Vehicle, Long> {

    List<Vehicle> findByDealerId(Long dealerId);

    List<Vehicle> findByModel(String model);

    List<Vehicle> findByStockGreaterThan(int minStock);

    @Query("SELECT v FROM Vehicle v WHERE v.dealerId = :dealerId AND v.stock > 0")
    List<Vehicle> findAvailableByDealer(Long dealerId);
}
