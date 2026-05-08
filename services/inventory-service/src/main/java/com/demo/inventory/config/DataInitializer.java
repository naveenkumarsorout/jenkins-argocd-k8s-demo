package com.demo.inventory.config;

import com.demo.inventory.model.Vehicle;
import com.demo.inventory.repository.VehicleRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
public class DataInitializer {

    @Bean
    @Profile("!test")
    CommandLineRunner initVehicleData(VehicleRepository repository) {
        return args -> {
            if (repository.count() == 0) {
                repository.save(new Vehicle(1L, "Toyota Camry", "XSE V6", 12));
                repository.save(new Vehicle(1L, "Honda Accord", "Sport 2.0T", 8));
                repository.save(new Vehicle(2L, "Ford F-150", "Lariat 4x4", 5));
                repository.save(new Vehicle(2L, "Chevrolet Silverado", "LTZ Z71", 3));
                repository.save(new Vehicle(3L, "BMW 3 Series", "330i xDrive", 7));
                repository.save(new Vehicle(3L, "Mercedes C-Class", "C300 4MATIC", 4));
                repository.save(new Vehicle(4L, "Toyota RAV4", "Prime XSE", 15));
                repository.save(new Vehicle(5L, "Tesla Model Y", "Long Range AWD", 0));
            }
        };
    }
}
