package com.demo.dealer;

import com.demo.dealer.model.Dealer;
import com.demo.dealer.repository.DealerRepository;
import com.demo.dealer.service.DealerService;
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
class DealerServiceTest {

    @Mock
    private DealerRepository dealerRepository;

    @InjectMocks
    private DealerService dealerService;

    private Dealer dealer;

    @BeforeEach
    void setUp() {
        dealer = new Dealer("AutoNation North", "Chicago", "NORTH", "contact@autonation.com");
        dealer.setId(1L);
    }

    @Test
    void getAllDealers_returnsAllDealers() {
        when(dealerRepository.findAll()).thenReturn(List.of(dealer));
        List<Dealer> result = dealerService.getAllDealers();
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getName()).isEqualTo("AutoNation North");
    }

    @Test
    void getDealerById_existingId_returnsDealer() {
        when(dealerRepository.findById(1L)).thenReturn(Optional.of(dealer));
        Dealer result = dealerService.getDealerById(1L);
        assertThat(result.getCity()).isEqualTo("Chicago");
    }

    @Test
    void getDealerById_missingId_throwsNotFound() {
        when(dealerRepository.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> dealerService.getDealerById(99L))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void createDealer_newEmail_savesAndReturns() {
        when(dealerRepository.existsByContactEmail(dealer.getContactEmail())).thenReturn(false);
        when(dealerRepository.save(dealer)).thenReturn(dealer);
        Dealer result = dealerService.createDealer(dealer);
        assertThat(result.getRegion()).isEqualTo("NORTH");
        verify(dealerRepository, times(1)).save(dealer);
    }

    @Test
    void createDealer_duplicateEmail_throwsConflict() {
        when(dealerRepository.existsByContactEmail(dealer.getContactEmail())).thenReturn(true);
        assertThatThrownBy(() -> dealerService.createDealer(dealer))
                .isInstanceOf(ResponseStatusException.class);
        verify(dealerRepository, never()).save(any());
    }

    @Test
    void getDealersByRegion_returnsFilteredList() {
        when(dealerRepository.findByRegion("NORTH")).thenReturn(List.of(dealer));
        List<Dealer> result = dealerService.getDealersByRegion("NORTH");
        assertThat(result).hasSize(1);
        assertThat(result.get(0).getRegion()).isEqualTo("NORTH");
    }
}
