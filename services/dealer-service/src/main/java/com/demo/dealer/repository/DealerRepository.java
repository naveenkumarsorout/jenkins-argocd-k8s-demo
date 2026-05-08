package com.demo.dealer.repository;

import com.demo.dealer.model.Dealer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DealerRepository extends JpaRepository<Dealer, Long> {

    List<Dealer> findByRegion(String region);

    List<Dealer> findByCity(String city);

    Optional<Dealer> findByContactEmail(String contactEmail);

    boolean existsByContactEmail(String contactEmail);
}
