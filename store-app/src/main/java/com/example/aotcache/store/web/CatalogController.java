package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.PRODUCTS;
import static com.example.aotcache.contract.ApiPaths.PRODUCT_BY_SKU_TEMPLATE;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.CatalogPageResponse;
import com.example.aotcache.contract.ProductDetailResponse;
import com.example.aotcache.store.service.CatalogService;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for the Catalog domain ({@code GET /api/products} and {@code GET /api/products/{sku}}),
 * emitting {@link ApiHeaders#EXECUTION_BRANCH} across all 5 Catalog execution branches.
 */
@RestController
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping(PRODUCTS)
    public ResponseEntity<CatalogPageResponse> listProducts(
            @RequestParam(name = "featuredOnly", required = false) @Nullable Boolean featuredOnly,
            @RequestParam(name = "category", required = false) @Nullable String category,
            @RequestParam(name = "minPrice", required = false) @Nullable BigDecimal minPrice,
            @RequestParam(name = "maxPrice", required = false) @Nullable BigDecimal maxPrice,
            @RequestParam(name = "sort", required = false) @Nullable String sort,
            @RequestParam(name = "page", required = false) @Nullable Integer page,
            @RequestParam(name = "size", required = false) @Nullable Integer size) {
        return BranchResponse.of(
                catalogService.browseProducts(featuredOnly, category, minPrice, maxPrice, sort, page, size));
    }

    @GetMapping(PRODUCT_BY_SKU_TEMPLATE)
    public ResponseEntity<ProductDetailResponse> getProductDetail(@PathVariable("sku") String sku) {
        return BranchResponse.of(catalogService.getProductBySku(sku));
    }
}
