package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiPaths.INVENTORY_RESERVE;
import static com.example.aotcache.contract.ApiPaths.inventoryBySku;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_IN_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.INVENTORY_LOW_STOCK_ALERT;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_FULL;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_OUT_OF_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.RESERVE_PARTIAL_ALLOWED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.aotcache.store.domain.InventoryItemEntity;
import com.example.aotcache.store.repository.InventoryRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:inventory_routes;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
class InventoryControllerIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private InventoryRepository inventory;

    @BeforeEach
    void seed() {
        inventory.deleteAllInBatch();
        inventory.saveAndFlush(new InventoryItemEntity("item", "SKU", 10, 2, 3, "WH", Instant.now()));
    }

    @Test
    void statusReportsInStock() throws Exception {
        mvc.perform(get(inventoryBySku("SKU")))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, INVENTORY_IN_STOCK.headerValue()))
                .andExpect(jsonPath("$.availableQuantity").value(10))
                .andExpect(jsonPath("$.reservedQuantity").value(2))
                .andExpect(jsonPath("$.lowStockAlert").value(false));
    }

    @Test
    void statusReportsThresholdAsLowStock() throws Exception {
        reserve(7, false).andExpect(status().isOk());
        mvc.perform(get(inventoryBySku("SKU")))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, INVENTORY_LOW_STOCK_ALERT.headerValue()))
                .andExpect(jsonPath("$.availableQuantity").value(3))
                .andExpect(jsonPath("$.scarcityThreshold").value(3))
                .andExpect(jsonPath("$.lowStockAlert").value(true));
    }

    @Test
    void fullReservationPersistsStock() throws Exception {
        reserve(4, false).andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_FULL.headerValue()))
                .andExpect(jsonPath("$.status").value("RESERVED_FULL"))
                .andExpect(jsonPath("$.reservationId").isNotEmpty())
                .andExpect(jsonPath("$.reservedQuantity").value(4))
                .andExpect(jsonPath("$.remainingAvailable").value(6));
        var item = inventory.findBySku("SKU").orElseThrow();
        assertThat(item.getAvailableQuantity()).isEqualTo(6);
        assertThat(item.getReservedQuantity()).isEqualTo(6);
    }

    @Test
    void partialReservationPersistsAvailableStock() throws Exception {
        reserve(12, true).andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_PARTIAL_ALLOWED.headerValue()))
                .andExpect(jsonPath("$.status").value("RESERVED_PARTIAL"))
                .andExpect(jsonPath("$.reservedQuantity").value(10))
                .andExpect(jsonPath("$.remainingAvailable").value(0));
        var item = inventory.findBySku("SKU").orElseThrow();
        assertThat(item.getAvailableQuantity()).isZero();
        assertThat(item.getReservedQuantity()).isEqualTo(12);
    }

    @Test
    void insufficientStockWithoutPartialDoesNotMutate() throws Exception {
        reserve(12, false).andExpect(status().isConflict())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_OUT_OF_STOCK.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("OUT_OF_STOCK"));
        var item = inventory.findBySku("SKU").orElseThrow();
        assertThat(item.getAvailableQuantity()).isEqualTo(10);
        assertThat(item.getReservedQuantity()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void reservationThatOverflowsReservedQuantityDoesNotMutate(boolean partial) throws Exception {
        inventory.deleteAllInBatch();
        inventory.saveAndFlush(new InventoryItemEntity(
                "item", "SKU", 2, Integer.MAX_VALUE - 1, 0, "WH", Instant.now()));

        reserve(partial ? 3 : 2, partial).andExpect(status().isConflict())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_OUT_OF_STOCK.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("INVENTORY_CAPACITY_EXCEEDED"));
        var item = inventory.findBySku("SKU").orElseThrow();
        assertThat(item.getAvailableQuantity()).isEqualTo(2);
        assertThat(item.getReservedQuantity()).isEqualTo(Integer.MAX_VALUE - 1);
    }

    @Test
    void exhaustedStockCannotBePartiallyReserved() throws Exception {
        reserve(10, false).andExpect(status().isOk());
        reserve(1, true).andExpect(status().isConflict())
                .andExpect(header().string(EXECUTION_BRANCH, RESERVE_OUT_OF_STOCK.headerValue()));
    }

    @Test
    void invalidQuantityIsRejectedWithoutMutation() throws Exception {
        reserve(0, false).andExpect(status().isBadRequest());
        assertThat(inventory.findBySku("SKU").orElseThrow().getAvailableQuantity()).isEqualTo(10);
    }

    @Test
    void missingSkuIsNotFound() throws Exception {
        mvc.perform(get(inventoryBySku("MISSING"))).andExpect(status().isNotFound());
    }

    private org.springframework.test.web.servlet.ResultActions reserve(int quantity, boolean partial) throws Exception {
        return mvc.perform(post(INVENTORY_RESERVE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"SKU\",\"customerId\":\"customer\",\"requestedQuantity\":"
                        + quantity + ",\"allowPartial\":" + partial + "}"));
    }
}
