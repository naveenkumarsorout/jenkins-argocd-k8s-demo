package com.demo.dealer;

import com.demo.dealer.controller.DealerController;
import com.demo.dealer.model.Dealer;
import com.demo.dealer.service.DealerService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DealerController.class)
@ActiveProfiles("test")
class DealerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private DealerService dealerService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void GET_dealers_returns200WithList() throws Exception {
        Dealer d = new Dealer("AutoNation North", "Chicago", "NORTH", "contact@autonation.com");
        d.setId(1L);
        when(dealerService.getAllDealers()).thenReturn(List.of(d));

        mockMvc.perform(get("/dealers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("AutoNation North"))
                .andExpect(jsonPath("$[0].region").value("NORTH"));
    }

    @Test
    void GET_dealers_byId_returns200() throws Exception {
        Dealer d = new Dealer("AutoNation North", "Chicago", "NORTH", "contact@autonation.com");
        d.setId(1L);
        when(dealerService.getDealerById(1L)).thenReturn(d);

        mockMvc.perform(get("/dealers/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value("Chicago"));
    }

    @Test
    void POST_dealers_returns201() throws Exception {
        Dealer d = new Dealer("New Dealer", "Boston", "EAST", "new@dealer.com");
        d.setId(2L);
        when(dealerService.createDealer(any(Dealer.class))).thenReturn(d);

        mockMvc.perform(post("/dealers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(d)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(2));
    }

    @Test
    void POST_dealers_invalidBody_returns400() throws Exception {
        Dealer invalid = new Dealer("", "", "", "not-an-email");

        mockMvc.perform(post("/dealers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest());
    }
}
