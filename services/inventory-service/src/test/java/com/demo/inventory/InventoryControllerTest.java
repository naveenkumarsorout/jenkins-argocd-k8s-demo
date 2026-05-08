package com.demo.inventory;

import com.demo.inventory.controller.InventoryController;
import com.demo.inventory.model.Vehicle;
import com.demo.inventory.service.InventoryService;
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

@WebMvcTest(InventoryController.class)
@ActiveProfiles("test")
class InventoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private InventoryService inventoryService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void GET_inventory_returns200WithList() throws Exception {
        Vehicle v = new Vehicle(1L, "Toyota Camry", "XSE V6", 10);
        v.setId(1L);
        when(inventoryService.getAllVehicles()).thenReturn(List.of(v));

        mockMvc.perform(get("/inventory"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].model").value("Toyota Camry"))
                .andExpect(jsonPath("$[0].stock").value(10));
    }

    @Test
    void GET_inventory_byId_returns200() throws Exception {
        Vehicle v = new Vehicle(1L, "Toyota Camry", "XSE V6", 10);
        v.setId(1L);
        when(inventoryService.getVehicleById(1L)).thenReturn(v);

        mockMvc.perform(get("/inventory/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variant").value("XSE V6"));
    }

    @Test
    void POST_inventory_returns201() throws Exception {
        Vehicle v = new Vehicle(2L, "Honda Accord", "Sport 2.0T", 5);
        v.setId(3L);
        when(inventoryService.createVehicle(any(Vehicle.class))).thenReturn(v);

        mockMvc.perform(post("/inventory")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(v)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(3));
    }

    @Test
    void POST_inventory_invalidBody_returns400() throws Exception {
        Vehicle invalid = new Vehicle(null, "", "", -1);

        mockMvc.perform(post("/inventory")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalid)))
                .andExpect(status().isBadRequest());
    }
}
