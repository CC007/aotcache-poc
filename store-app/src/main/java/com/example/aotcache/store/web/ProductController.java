package com.example.aotcache.store.web;

import com.example.aotcache.store.contract.ProductCatalogResponse;
import com.example.aotcache.store.contract.ProductDetailResponse;
import com.example.aotcache.store.service.BranchOutcome;
import com.example.aotcache.store.service.CatalogService;
import com.example.aotcache.store.telemetry.BranchTelemetryRegistry;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final CatalogService catalogService;
    private final BranchTelemetryRegistry telemetryRegistry;

    public ProductController(CatalogService catalogService, BranchTelemetryRegistry telemetryRegistry) {
        this.catalogService = catalogService;
        this.telemetryRegistry = telemetryRegistry;
    }

    @GetMapping
    public ResponseEntity<ProductCatalogResponse> listProducts(
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "minPrice", required = false) BigDecimal minPrice,
            @RequestParam(name = "maxPrice", required = false) BigDecimal maxPrice,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "limit", required = false) Integer limit
    ) {
        BranchOutcome<ProductCatalogResponse> outcome =
                catalogService.browseProducts(category, minPrice, maxPrice, sort, limit);
        return telemetryRegistry.respond(HttpStatus.OK, outcome.branch(), outcome.payload());
    }

    @GetMapping("/{sku}")
    public ResponseEntity<ProductDetailResponse> getProductDetail(@PathVariable("sku") String sku) {
        BranchOutcome<ProductDetailResponse> outcome = catalogService.getProductBySku(sku);
        return telemetryRegistry.respond(HttpStatus.OK, outcome.branch(), outcome.payload());
    }
}
