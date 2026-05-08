package com.demo.dealer.config;

import com.demo.dealer.model.Dealer;
import com.demo.dealer.repository.DealerRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
public class DataInitializer {

    @Bean
    @Profile("!test")
    CommandLineRunner initDealerData(DealerRepository repository) {
        return args -> {
            if (repository.count() == 0) {
                repository.save(new Dealer("AutoNation North", "Chicago", "NORTH", "contact@autonation-north.com"));
                repository.save(new Dealer("Midwest Motors", "Detroit", "NORTH", "info@midwestmotors.com"));
                repository.save(new Dealer("SunBelt Auto", "Atlanta", "SOUTH", "sales@sunbeltauto.com"));
                repository.save(new Dealer("Pacific Drive", "Los Angeles", "WEST", "hello@pacificdrive.com"));
                repository.save(new Dealer("Capital Cars", "Washington DC", "EAST", "fleet@capitalcars.com"));
            }
        };
    }
}
