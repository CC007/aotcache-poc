package com.example.aotcache.client.utils;

import com.example.aotcache.contract.ApiHeaders;
import com.example.aotcache.contract.ProductSort;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Stateless utility enum for pure URI normalization, query parameter encoding,
 * path segment encoding, and endpoint path construction in {@code :store-client}.
 */
public enum ClientUris {
    ;

    /**
     * Validates that {@code uri} specifies scheme and host, and strips any trailing slashes.
     */
    public static URI normalizeBaseUri(URI uri) {
        Objects.requireNonNull(uri, "baseUri");
        if (uri.getScheme() == null || uri.getHost() == null) {
            throw new IllegalArgumentException("baseUri must specify scheme and host: " + uri);
        }
        String raw = uri.toString();
        while (raw.endsWith("/")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        return URI.create(raw);
    }

    /**
     * Builds a loopback {@code http://127.0.0.1:<port>} base {@link URI} after validating port range.
     */
    public static URI localhostUri(int port) {
        if (port <= 0 || port > 65_535) {
            throw new IllegalArgumentException("port must be in 1..65535, got: " + port);
        }
        return URI.create("http://127.0.0.1:" + port);
    }

    /**
     * Resolves {@code pathAndQuery} against a normalized {@code baseUri}, ensuring a leading slash.
     */
    public static URI resolvePath(URI normalizedBaseUri, String pathAndQuery) {
        Objects.requireNonNull(normalizedBaseUri, "normalizedBaseUri");
        Objects.requireNonNull(pathAndQuery, "pathAndQuery");
        String normalizedPath = pathAndQuery.startsWith("/") ? pathAndQuery : "/" + pathAndQuery;
        return URI.create(normalizedBaseUri + normalizedPath);
    }

    /**
     * URL-encodes a query parameter value using UTF-8.
     */
    public static String encodeQueryParam(String value) {
        Objects.requireNonNull(value, "value");
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /**
     * Percent-encodes a single URI path segment using UTF-8 (encoding spaces as {@code %20}).
     */
    public static String encodePathSegment(String segment) {
        Objects.requireNonNull(segment, "segment");
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * Builds the {@code /api/products} request path with optional filter, sort, and pagination parameters.
     */
    public static String catalogProductsPath(
            Boolean featuredOnly,
            String category,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            ProductSort sort,
            Integer page,
            Integer size
    ) {
        List<String> queryParams = new ArrayList<>();
        if (featuredOnly != null) {
            queryParams.add("featuredOnly=" + featuredOnly);
        }
        if (category != null && !category.isBlank()) {
            queryParams.add("category=" + encodeQueryParam(category));
        }
        if (minPrice != null) {
            queryParams.add("minPrice=" + encodeQueryParam(minPrice.toPlainString()));
        }
        if (maxPrice != null) {
            queryParams.add("maxPrice=" + encodeQueryParam(maxPrice.toPlainString()));
        }
        if (sort != null) {
            queryParams.add("sort=" + encodeQueryParam(sort.name()));
        }
        if (page != null) {
            queryParams.add("page=" + page);
        }
        if (size != null) {
            queryParams.add("size=" + size);
        }
        return queryParams.isEmpty()
                ? ApiHeaders.PRODUCTS_PATH
                : ApiHeaders.PRODUCTS_PATH + "?" + String.join("&", queryParams);
    }

    /**
     * Builds {@code /api/products/{sku}} with encoded SKU segment.
     */
    public static String productDetailPath(String sku) {
        Objects.requireNonNull(sku, "sku");
        return ApiHeaders.PRODUCTS_PATH + "/" + encodePathSegment(sku);
    }

    /**
     * Builds {@code /api/inventory/{sku}} with encoded SKU segment.
     */
    public static String inventoryStatusPath(String sku) {
        Objects.requireNonNull(sku, "sku");
        return "/api/inventory/" + encodePathSegment(sku);
    }

    /**
     * Builds {@code /api/orders/{orderId}} with encoded order ID segment.
     */
    public static String orderDetailPath(String orderId) {
        Objects.requireNonNull(orderId, "orderId");
        return ApiHeaders.ORDERS_PATH + "/" + encodePathSegment(orderId);
    }
}
