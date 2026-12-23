package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.aotcache.store.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(InventoryController.class)
class InventoryConflictTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private InventoryService inventoryService;

    @Test
    void optimisticLockFailureReturnsDefinedConflict() throws Exception {
        when(inventoryService.reserve(any())).thenThrow(new OptimisticLockingFailureException("stale"));
        mvc.perform(post(INVENTORY_RESERVE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"SKU\",\"customerId\":\"customer\",\"requestedQuantity\":1}"))
                .andExpect(status().isConflict())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_OUT_OF_STOCK.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("INVENTORY_CONFLICT"));
    }
}
