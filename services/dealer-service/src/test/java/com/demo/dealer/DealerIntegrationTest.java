package com.demo.dealer;

import com.demo.dealer.model.Dealer;
import com.demo.dealer.repository.DealerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DealerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DealerRepository dealerRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void cleanup() {
        dealerRepository.deleteAll();
    }

    @Test
    void createAndRetrieveDealer_fullFlow() throws Exception {
        Dealer dealer = new Dealer("Test Dealer", "New York", "EAST", "test@testdealer.com");

        mockMvc.perform(post("/dealers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dealer)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Test Dealer"));

        mockMvc.perform(get("/dealers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].contactEmail").value("test@testdealer.com"));
    }
}
