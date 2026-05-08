package com.demo.dealer.service;

import com.demo.dealer.model.Dealer;
import com.demo.dealer.repository.DealerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class DealerService {

    private final DealerRepository dealerRepository;

    public DealerService(DealerRepository dealerRepository) {
        this.dealerRepository = dealerRepository;
    }

    public List<Dealer> getAllDealers() {
        return dealerRepository.findAll();
    }

    public Dealer getDealerById(Long id) {
        return dealerRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Dealer not found with id: " + id));
    }

    public Dealer createDealer(Dealer dealer) {
        if (dealerRepository.existsByContactEmail(dealer.getContactEmail())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Dealer already exists with email: " + dealer.getContactEmail());
        }
        return dealerRepository.save(dealer);
    }

    public List<Dealer> getDealersByRegion(String region) {
        return dealerRepository.findByRegion(region);
    }
}
