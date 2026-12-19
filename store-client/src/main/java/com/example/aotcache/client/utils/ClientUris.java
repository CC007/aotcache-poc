package com.example.aotcache.client.utils;

import com.example.aotcache.contract.ApiPaths;
import com.example.aotcache.contract.ProductSort;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Stateless utility enum for pure URI normalization, query parameter encoding,
 * path segment encoding, and catalog query path construction in {@code :store-client}.
 */
public enum ClientUris {
    ; // no instance

    /**
     * Validates that {@code uri} specifies scheme and host, and strips any trailing slashes.
     */
    public static URI normalizeBaseUri(URI uri) {
        Objects.requireNonNull(uri, "baseUri");
        if (uri.getScheme() == null || uri.getHost() == null) {
            throw new IllegalArgumentException("baseUri must specify scheme and host: " + uri);
        }
        var raw = uri.toString();
        return URI.create(stripTrailingSlashes(raw));
    }

    private static String stripTrailingSlashes(String raw) {
        for (var i = raw.length(); i > 0; i--) {
            if (raw.charAt(i - 1) != '/') {
                return raw.substring(0, i);
            }
        }
        return "";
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
        var normalizedPath = pathAndQuery.startsWith("/") ? pathAndQuery : "/" + pathAndQuery;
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
            @Nullable Boolean featuredOnly,
            @Nullable String category,
            @Nullable BigDecimal minPrice,
            @Nullable BigDecimal maxPrice,
            @Nullable ProductSort sort,
            @Nullable Integer page,
            @Nullable Integer size
    ) {
        var queryParams = new ArrayList<String>();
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
                ? ApiPaths.PRODUCTS
                : ApiPaths.PRODUCTS + "?" + String.join("&", queryParams);
    }
}
