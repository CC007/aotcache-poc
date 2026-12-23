package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

import com.example.aotcache.store.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;

class InventoryConflictTest {

    @Test
    void optimisticLockFailureReturnsDefinedConflict() throws Exception {
        var inventoryService = mock(InventoryService.class);
        var mvc = standaloneSetup(new InventoryController(inventoryService))
                .setControllerAdvice(new GlobalApiExceptionHandler()).build();
        when(inventoryService.reserve(any())).thenThrow(new OptimisticLockingFailureException("stale"));
        mvc.perform(post(INVENTORY_RESERVE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"SKU\",\"customerId\":\"customer\",\"requestedQuantity\":1}"))
                .andExpect(status().isConflict())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_OUT_OF_STOCK.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("INVENTORY_CONFLICT"));
    }
}
