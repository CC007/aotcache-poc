package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiHeaders.EXECUTION_BRANCH;
import static com.example.aotcache.contract.ApiHeaders.IDEMPOTENCY_KEY;
import static com.example.aotcache.contract.ApiPaths.ORDERS;
import static com.example.aotcache.contract.ApiPaths.orderById;
import static com.example.aotcache.contract.CustomerTier.STANDARD;
import static com.example.aotcache.contract.CustomerTier.VIP;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_EXPEDITED_VIP;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_CREATED_STANDARD;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_IDEMPOTENT_REPLAY;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_REJECTED_INSUFFICIENT_STOCK;
import static com.example.aotcache.contract.ExecutionBranch.ORDER_VALIDATION_ERROR;
import static com.example.aotcache.contract.OrderStatus.CONFIRMED;
import static com.example.aotcache.contract.OrderStatus.EXPEDITED_VIP;
import static com.example.aotcache.store.web.OrderController.ORDER_FOUND_BRANCH;
import static com.example.aotcache.store.web.OrderController.ORDER_NOT_FOUND_BRANCH;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.OrderLineResponse;
import com.example.aotcache.contract.OrderResponse;
import com.example.aotcache.contract.OrderStatus;
import com.example.aotcache.store.service.OrderService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = OrderController.class)
@ContextConfiguration(
        classes = {
            OrderController.class,
            GlobalApiExceptionHandler.class
        })
class OrderWebMvcTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-06-15T12:00:00Z");

    private static final String VALID_STANDARD_ORDER_JSON = """
            {
              "customerId": "cust-1",
              "customerTier": "STANDARD",
              "paymentToken": "tok_valid_1",
              "expeditedShipping": false,
              "items": [{"sku": "SKU-HOT-001", "quantity": 1}]
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @Test
    void postOrdersStandardBranchReturns201CreatedWithExecutionBranchHeader() throws Exception {
        when(orderService.createOrder(any(), eq("idem-std-1")))
                .thenReturn(BranchResult.of(
                        ORDER_CREATED_STANDARD,
                        sampleOrder("ORD-STD-1", "idem-std-1", false, STANDARD, CONFIRMED, false)));

        mockMvc.perform(post(ORDERS)
                        .contentType(APPLICATION_JSON)
                        .header(IDEMPOTENCY_KEY, "idem-std-1")
                        .content(VALID_STANDARD_ORDER_JSON))
                .andExpect(status().isCreated())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_CREATED_STANDARD.headerValue()))
                .andExpect(jsonPath("$.orderId").value("ORD-STD-1"))
                .andExpect(jsonPath("$.idempotentReplay").value(false));
    }

    @Test
    void postOrdersExpeditedVipBranchReturns201CreatedWithExecutionBranchHeader() throws Exception {
        when(orderService.createOrder(any(), eq("idem-vip-1")))
                .thenReturn(BranchResult.of(
                        ORDER_CREATED_EXPEDITED_VIP,
                        sampleOrder("ORD-VIP-1", "idem-vip-1", false, VIP, EXPEDITED_VIP, true)));

        mockMvc.perform(post(ORDERS)
                        .contentType(APPLICATION_JSON)
                        .header(IDEMPOTENCY_KEY, "idem-vip-1")
                        .content("""
                                {
                                  "customerId": "cust-vip-1",
                                  "customerTier": "VIP",
                                  "paymentToken": "tok_valid_vip_1",
                                  "expeditedShipping": true,
                                  "items": [{"sku": "SKU-HOT-001", "quantity": 1}]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_CREATED_EXPEDITED_VIP.headerValue()))
                .andExpect(jsonPath("$.orderId").value("ORD-VIP-1"))
                .andExpect(jsonPath("$.expedited").value(true));
    }

    @Test
    void postOrdersIdempotentReplayReturns200WithOrderIdempotentReplayHeader() throws Exception {
        when(orderService.createOrder(any(), eq("idem-replay-1")))
                .thenReturn(BranchResult.of(
                        ORDER_IDEMPOTENT_REPLAY,
                        sampleOrder("ORD-STD-1", "idem-replay-1", true, STANDARD, CONFIRMED, false)));

        mockMvc.perform(post(ORDERS)
                        .contentType(APPLICATION_JSON)
                        .header(IDEMPOTENCY_KEY, "idem-replay-1")
                        .content(VALID_STANDARD_ORDER_JSON))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_IDEMPOTENT_REPLAY.headerValue()))
                .andExpect(jsonPath("$.orderId").value("ORD-STD-1"))
                .andExpect(jsonPath("$.idempotentReplay").value(true));
    }

    @Test
    void postOrdersInsufficientStockExceptionEmits409ConflictAndBranchHeader() throws Exception {
        when(orderService.createOrder(any(), eq("idem-oos-1")))
                .thenThrow(new BranchBusinessException(
                        ORDER_REJECTED_INSUFFICIENT_STOCK,
                        "INSUFFICIENT_STOCK",
                        "Insufficient stock for SKU 'SKU-OOS-001'",
                        Map.of("sku", "SKU-OOS-001")));

        mockMvc.perform(post(ORDERS)
                        .contentType(APPLICATION_JSON)
                        .header(IDEMPOTENCY_KEY, "idem-oos-1")
                        .content(VALID_STANDARD_ORDER_JSON))
                .andExpect(status().isConflict())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_REJECTED_INSUFFICIENT_STOCK.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.branch").value(ORDER_REJECTED_INSUFFICIENT_STOCK.name()));
    }

    @Test
    void exhaustedStockConflictsReturnConflictBranch() throws Exception {
        when(orderService.createOrder(any(), eq("idem-conflict")))
                .thenThrow(new OptimisticLockingFailureException("conflict"));

        mockMvc.perform(post(ORDERS)
                        .contentType(APPLICATION_JSON)
                        .header(IDEMPOTENCY_KEY, "idem-conflict")
                        .content(VALID_STANDARD_ORDER_JSON))
                .andExpect(status().isConflict())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_REJECTED_INSUFFICIENT_STOCK.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("INVENTORY_CONFLICT"));
        verify(orderService, org.mockito.Mockito.times(3)).createOrder(any(), eq("idem-conflict"));
    }

    @Test
    void postOrdersBeanValidationFailureEmits400OrderValidationErrorBranch() throws Exception {
        mockMvc.perform(post(ORDERS)
                        .contentType(APPLICATION_JSON)
                        .header(IDEMPOTENCY_KEY, "idem-invalid-1")
                        .content("""
                                {
                                  "customerId": "   ",
                                  "customerTier": "STANDARD",
                                  "paymentToken": "",
                                  "expeditedShipping": false,
                                  "items": [{"sku": "", "quantity": 0}]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_VALIDATION_ERROR.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.branch").value(ORDER_VALIDATION_ERROR.name()))
                .andExpect(jsonPath("$.details.customerId").exists())
                .andExpect(jsonPath("$.details.paymentToken").exists());

        verify(orderService, never()).createOrder(any(), any());
    }

    @Test
    void postOrdersEmptyItemsListEmits400OrderValidationErrorBranch() throws Exception {
        mockMvc.perform(post(ORDERS)
                        .contentType(APPLICATION_JSON)
                        .header(IDEMPOTENCY_KEY, "idem-empty-items")
                        .content("""
                                {
                                  "customerId": "cust-1",
                                  "customerTier": "STANDARD",
                                  "paymentToken": "tok_valid_1",
                                  "expeditedShipping": false,
                                  "items": []
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_VALIDATION_ERROR.headerValue()))
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.items").exists());

        verify(orderService, never()).createOrder(any(), any());
    }

    @Test
    void getOrderByIdReturns200WithOrderFoundHeaderWhenOrderExists() throws Exception {
        when(orderService.findOrderById("ord-seed-001"))
                .thenReturn(Optional.of(
                        sampleOrder("ord-seed-001", "idem-seed-replay-001", false, STANDARD, CONFIRMED, false)));

        mockMvc.perform(get(orderById("ord-seed-001")))
                .andExpect(status().isOk())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_FOUND_BRANCH))
                .andExpect(jsonPath("$.orderId").value("ord-seed-001"));
    }

    @Test
    void getOrderByIdReturns404WithOrderNotFoundHeaderWhenOrderMissing() throws Exception {
        when(orderService.findOrderById("ord-missing-999"))
                .thenReturn(Optional.empty());

        mockMvc.perform(get(orderById("ord-missing-999")))
                .andExpect(status().isNotFound())
                .andExpect(header().string(EXECUTION_BRANCH, ORDER_NOT_FOUND_BRANCH))
                .andExpect(jsonPath("$.errorCode").value(ORDER_NOT_FOUND_BRANCH))
                .andExpect(jsonPath("$.details.orderId").value("ord-missing-999"));
    }

    private static OrderResponse sampleOrder(
            String orderId,
            String idempotencyKey,
            boolean idempotentReplay,
            CustomerTier tier,
            OrderStatus status,
            boolean expedited) {
        return new OrderResponse(
                orderId,
                idempotencyKey,
                idempotentReplay,
                "cust-1",
                tier,
                status,
                expedited,
                expedited ? 150 : 79,
                List.of(new OrderLineResponse(
                        "SKU-HOT-001",
                        "Featured Product SKU-HOT-001",
                        1,
                        new BigDecimal("79.99"),
                        new BigDecimal("79.99"))),
                new BigDecimal("79.99"),
                new BigDecimal("0.00"),
                expedited ? new BigDecimal("0.00") : new BigDecimal("7.99"),
                new BigDecimal("6.40"),
                expedited ? new BigDecimal("86.39") : new BigDecimal("94.38"),
                FIXED_INSTANT);
    }
}
