package com.example.aotcache.dbsetup;

import java.util.List;

/**
 * Portable relational SQL DDL definitions matching {@code :store-app}'s JPA entity mappings for
 * Hibernate {@code ddl-auto: validate} across H2 and SQLite.
 */
public enum StoreSchemaSql {
    ; // no instance

    /**
     * Returns ordered SQL DDL statements creating all tables and indexes expected by {@code :store-app}.
     */
    public static List<String> createSchemaStatements(boolean sqlite) {
        String timestampType = sqlite ? "TIMESTAMP" : "TIMESTAMP WITH TIME ZONE";
        return List.of(
                """
                CREATE TABLE products (
                    id VARCHAR(36) NOT NULL,
                    sku VARCHAR(64) NOT NULL,
                    name VARCHAR(200) NOT NULL,
                    category VARCHAR(64) NOT NULL,
                    description VARCHAR(1000) NOT NULL,
                    unit_price NUMERIC(12, 2) NOT NULL,
                    weight_kg NUMERIC(8, 3) NOT NULL,
                    popularity_score INTEGER NOT NULL,
                    featured BOOLEAN NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    replacement_skus_csv VARCHAR(512),
                    created_at %s NOT NULL,
                    CONSTRAINT pk_products PRIMARY KEY (id),
                    CONSTRAINT uk_products_sku UNIQUE (sku)
                )
                """.formatted(timestampType),
                "CREATE UNIQUE INDEX idx_products_sku ON products (sku)",
                "CREATE INDEX idx_products_category_status ON products (category, status)",
                "CREATE INDEX idx_products_featured_status ON products (featured, status)",
                """
                CREATE TABLE inventory_items (
                    id VARCHAR(36) NOT NULL,
                    sku VARCHAR(64) NOT NULL,
                    available_quantity INTEGER NOT NULL,
                    reserved_quantity INTEGER NOT NULL,
                    low_stock_threshold INTEGER NOT NULL,
                    warehouse_code VARCHAR(32) NOT NULL,
                    updated_at %s NOT NULL,
                    version BIGINT NOT NULL,
                    CONSTRAINT pk_inventory_items PRIMARY KEY (id),
                    CONSTRAINT uk_inventory_items_sku UNIQUE (sku)
                )
                """.formatted(timestampType),
                "CREATE UNIQUE INDEX idx_inventory_sku ON inventory_items (sku)",
                """
                CREATE TABLE promo_codes (
                    id VARCHAR(36) NOT NULL,
                    code VARCHAR(64) NOT NULL,
                    description VARCHAR(255) NOT NULL,
                    discount_percent NUMERIC(5, 2) NOT NULL,
                    flat_discount_amount NUMERIC(12, 2) NOT NULL,
                    minimum_spend NUMERIC(12, 2) NOT NULL,
                    active BOOLEAN NOT NULL,
                    starts_at %s NOT NULL,
                    expires_at %s NOT NULL,
                    max_uses INTEGER,
                    current_uses INTEGER NOT NULL,
                    CONSTRAINT pk_promo_codes PRIMARY KEY (id),
                    CONSTRAINT uk_promo_codes_code UNIQUE (code)
                )
                """.formatted(timestampType, timestampType),
                "CREATE UNIQUE INDEX idx_promo_codes_code ON promo_codes (code)",
                """
                CREATE TABLE orders (
                    id VARCHAR(64) NOT NULL,
                    customer_id VARCHAR(64) NOT NULL,
                    customer_tier VARCHAR(32) NOT NULL,
                    status VARCHAR(32) NOT NULL,
                    expedited BOOLEAN NOT NULL,
                    idempotency_key VARCHAR(128),
                    promo_code VARCHAR(64),
                    subtotal NUMERIC(12, 2) NOT NULL,
                    discount_total NUMERIC(12, 2) NOT NULL,
                    tax_amount NUMERIC(12, 2) NOT NULL,
                    shipping_fee NUMERIC(12, 2) NOT NULL,
                    grand_total NUMERIC(12, 2) NOT NULL,
                    loyalty_points_earned INTEGER NOT NULL,
                    cached_response_payload VARCHAR(4096),
                    created_at %s NOT NULL,
                    CONSTRAINT pk_orders PRIMARY KEY (id),
                    CONSTRAINT uk_orders_idempotency_key UNIQUE (idempotency_key)
                )
                """.formatted(timestampType),
                "CREATE INDEX idx_orders_customer_id ON orders (customer_id)",
                "CREATE UNIQUE INDEX idx_orders_idempotency_key ON orders (idempotency_key)",
                """
                CREATE TABLE order_items (
                    id VARCHAR(36) NOT NULL,
                    order_id VARCHAR(64) NOT NULL,
                    sku VARCHAR(64) NOT NULL,
                    product_name VARCHAR(200) NOT NULL,
                    quantity INTEGER NOT NULL,
                    unit_price NUMERIC(12, 2) NOT NULL,
                    line_total NUMERIC(12, 2) NOT NULL,
                    CONSTRAINT pk_order_items PRIMARY KEY (id),
                    CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES orders (id)
                )
                """,
                "CREATE INDEX idx_order_items_order_id ON order_items (order_id)",
                "CREATE INDEX idx_order_items_sku ON order_items (sku)");
    }
}
