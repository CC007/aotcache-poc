package com.example.aotcache.benchmark.helper;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;

/**
 * Self-contained JDK-only HTTP stub server (no third-party dependencies so it can be packaged into a
 * tiny runnable JAR and trained/executed under Java 27 {@code -XX:AOTCacheOutput} / {@code -XX:AOTCache}).
 */
public final class StubStoreServerMain {

    private static final String HEADER_EXECUTION_BRANCH = "X-Execution-Branch";
    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";

    private StubStoreServerMain() {
    }

    public static void main(String[] args) throws Exception {
        long startupEpochMs = System.currentTimeMillis();
        long startupNanos = System.nanoTime();

        int port = 0;
        String dbEngine = "h2";
        String dbDir = "";
        for (String arg : args) {
            if (arg.startsWith("--server.port=")) {
                port = Integer.parseInt(arg.substring("--server.port=".length()));
            } else if (arg.startsWith("--app.db.engine=")) {
                dbEngine = arg.substring("--app.db.engine=".length());
            } else if (arg.startsWith("--app.db.dir=")) {
                dbDir = arg.substring("--app.db.dir=".length());
            }
        }

        if (!dbDir.isEmpty()) {
            Path p = Path.of(dbDir);
            Files.createDirectories(p);
            String fileName = "sqlite".equalsIgnoreCase(dbEngine) ? "store.db" : "store.mv.db";
            Files.writeString(p.resolve(fileName), "stub-db-" + dbEngine, StandardCharsets.UTF_8);
        }

        HttpServer server = startEmbeddedStub(port, dbEngine, dbDir, startupEpochMs, startupNanos);
        CountDownLatch latch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0);
            latch.countDown();
        }, "stub-store-shutdown"));
        latch.await();
    }

    public static HttpServer startEmbeddedStub(
            int port,
            String dbEngine,
            String dbDir,
            long startupEpochMs,
            long startupNanos
    ) throws IOException {
        List<String> aotFlags = ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(f -> f.contains("AOT"))
                .toList();

        Map<String, String> idempotentOrders = new ConcurrentHashMap<>();
        AtomicInteger orderSeq = new AtomicInteger(1000);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/api/health", ex -> {
            String flagsJson = aotFlags.stream()
                    .map(f -> "\"" + escJson(f) + "\"")
                    .collect(Collectors.joining(","));
            String body = "{"
                    + "\"status\":\"UP\","
                    + "\"startupEpochMillis\":" + startupEpochMs + ","
                    + "\"startupNanoTime\":" + startupNanos + ","
                    + "\"readyEpochMillis\":" + System.currentTimeMillis() + ","
                    + "\"databaseEngine\":\"" + escJson(dbEngine) + "\","
                    + "\"databaseFilePath\":\"" + escJson(dbDir) + "\","
                    + "\"javaVersion\":\"" + escJson(Runtime.version().toString()) + "\","
                    + "\"aotCacheActive\":" + (!aotFlags.isEmpty()) + ","
                    + "\"jvmAotArguments\":[" + flagsJson + "]"
                    + "}";
            respond(ex, 200, null, body);
        });

        server.createContext("/api/products", ex -> {
            String path = ex.getRequestURI().getPath();
            String query = ex.getRequestURI().getRawQuery();
            if ("/api/products".equals(path)) {
                String branch = (query == null || query.isBlank())
                        ? "CATALOG_FAST_HOT_LIST"
                        : "CATALOG_FILTERED_SORTED";
                String catalogJson = """
                        {
                          "items": [
                            {"sku":"SKU-0001","name":"Flash Earbuds","category":"ELECTRONICS","unitPrice":79.99,"status":"ACTIVE","featured":true,"popularityScore":98,"availableStock":120},
                            {"sku":"SKU-0002","name":"Gaming Mouse","category":"GAMING","unitPrice":59.50,"status":"ACTIVE","featured":true,"popularityScore":92,"availableStock":85},
                            {"sku":"SKU-LOW-01","name":"Limited Hoodie","category":"APPAREL","unitPrice":49.00,"status":"ACTIVE","featured":false,"popularityScore":80,"availableStock":4},
                            {"sku":"SKU-OOS-01","name":"SoldOut Console","category":"GAMING","unitPrice":499.00,"status":"ACTIVE","featured":true,"popularityScore":99,"availableStock":0},
                            {"sku":"SKU-DISC-01","name":"Legacy Cable","category":"ELECTRONICS","unitPrice":12.00,"status":"DISCONTINUED","featured":false,"popularityScore":20,"availableStock":0}
                          ],
                          "totalElements": 5,
                          "hotList": true
                        }
                        """;
                respond(ex, 200, branch, catalogJson);
            } else {
                String sku = path.substring("/api/products/".length());
                if (sku.contains("MISSING")) {
                    respond(ex, 404, "PRODUCT_NOT_FOUND", "{\"code\":\"NOT_FOUND\"}");
                } else if (sku.contains("DISC")) {
                    respond(ex, 200, "PRODUCT_DETAIL_DISCONTINUED",
                            "{\"sku\":\"" + escJson(sku) + "\",\"status\":\"DISCONTINUED\",\"replacementSkus\":[\"SKU-0001\"]}");
                } else {
                    respond(ex, 200, "PRODUCT_DETAIL_ACTIVE",
                            "{\"sku\":\"" + escJson(sku) + "\",\"status\":\"ACTIVE\",\"availableStock\":100}");
                }
            }
        });

        server.createContext("/api/pricing/quote", ex -> {
            String reqBody = readBody(ex);
            if (reqBody.contains("EXPIRED")) {
                respond(ex, 422, "QUOTE_PROMO_REJECTED", "{\"code\":\"PROMO_REJECTED\"}");
            } else if (reqBody.contains("FLASH10") || reqBody.contains("SUMMER20")) {
                respond(ex, 200, "QUOTE_PROMO_APPLIED", "{\"grandTotal\":120.00}");
            } else if (reqBody.contains("\"VIP\"") || reqBody.contains("\"PLATINUM\"")) {
                respond(ex, 200, "QUOTE_VIP_TIER", "{\"grandTotal\":85.00}");
            } else if (reqBody.contains("\"quantity\":5")
                    || reqBody.contains("\"quantity\":6")
                    || reqBody.contains("\"quantity\":7")
                    || reqBody.contains("\"quantity\":8")) {
                respond(ex, 200, "QUOTE_BULK_DISCOUNT", "{\"grandTotal\":220.00}");
            } else {
                respond(ex, 200, "QUOTE_STANDARD", "{\"grandTotal\":95.00}");
            }
        });

        server.createContext("/api/inventory", ex -> {
            String path = ex.getRequestURI().getPath();
            if ("/api/inventory/reserve".equals(path)) {
                String reqBody = readBody(ex);
                if (reqBody.contains("\"allowPartial\":true")) {
                    respond(ex, 200, "RESERVE_PARTIAL_ALLOWED",
                            "{\"reservationId\":\"RES-P\",\"status\":\"PARTIALLY_RESERVED\",\"reservedQuantity\":4}");
                } else if (reqBody.contains("50000") || reqBody.contains("OOS")) {
                    respond(ex, 409, "RESERVE_OUT_OF_STOCK", "{\"code\":\"OUT_OF_STOCK\"}");
                } else {
                    respond(ex, 200, "RESERVE_FULL",
                            "{\"reservationId\":\"RES-F\",\"status\":\"RESERVED\",\"reservedQuantity\":1}");
                }
            } else {
                String sku = path.substring("/api/inventory/".length());
                if (sku.toUpperCase(Locale.ROOT).contains("LOW")) {
                    respond(ex, 200, "INVENTORY_LOW_STOCK_ALERT",
                            "{\"sku\":\"" + escJson(sku) + "\",\"availableQuantity\":4,\"lowStockAlert\":true}");
                } else {
                    respond(ex, 200, "INVENTORY_IN_STOCK",
                            "{\"sku\":\"" + escJson(sku) + "\",\"availableQuantity\":120,\"lowStockAlert\":false}");
                }
            }
        });

        server.createContext("/api/orders", ex -> {
            String path = ex.getRequestURI().getPath();
            if ("/api/orders".equals(path)) {
                String reqBody = readBody(ex);
                String idemKey = ex.getRequestHeaders().getFirst(HEADER_IDEMPOTENCY_KEY);
                if (reqBody.contains("\"items\":[]") || reqBody.contains("\"customerId\":\"\"")) {
                    respond(ex, 400, "ORDER_VALIDATION_ERROR", "{\"code\":\"VALIDATION_ERROR\"}");
                } else if (reqBody.contains("50000") || reqBody.contains("OOS")) {
                    respond(ex, 409, "ORDER_REJECTED_INSUFFICIENT_STOCK", "{\"code\":\"INSUFFICIENT_STOCK\"}");
                } else if (idemKey != null && idempotentOrders.containsKey(idemKey)) {
                    String existingId = idempotentOrders.get(idemKey);
                    respond(ex, 200, "ORDER_IDEMPOTENT_REPLAY",
                            "{\"orderId\":\"" + existingId + "\",\"idempotentReplay\":true,\"status\":\"CONFIRMED\"}");
                } else {
                    String newOrderId = "ORD-" + orderSeq.incrementAndGet();
                    if (idemKey != null && !idemKey.isBlank()) {
                        idempotentOrders.put(idemKey, newOrderId);
                    }
                    idempotentOrders.put("__known__" + newOrderId, newOrderId);
                    boolean vip = reqBody.contains("\"expeditedShipping\":true");
                    String branch = vip ? "ORDER_CREATED_EXPEDITED_VIP" : "ORDER_CREATED_STANDARD";
                    respond(ex, 201, branch,
                            "{\"orderId\":\"" + newOrderId + "\",\"status\":\"CONFIRMED\",\"expedited\":" + vip + "}");
                }
            } else {
                String orderId = path.substring("/api/orders/".length());
                if (orderId.contains("MISSING")) {
                    respond(ex, 404, "ORDER_NOT_FOUND", "{\"code\":\"ORDER_NOT_FOUND\"}");
                } else {
                    respond(ex, 200, "ORDER_FOUND",
                            "{\"orderId\":\"" + escJson(orderId) + "\",\"status\":\"CONFIRMED\"}");
                }
            }
        });

        server.start();
        return server;
    }

    /**
     * Packages {@link StubStoreServerMain} (and any synthetic inner classes) into a standalone runnable JAR.
     */
    public static Path buildRunnableStubJar(Path targetJar) throws IOException {
        Files.createDirectories(targetJar.toAbsolutePath().normalize().getParent());

        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, StubStoreServerMain.class.getName());

        String classResource = StubStoreServerMain.class.getName().replace('.', '/') + ".class";
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(targetJar), manifest);
             InputStream in = StubStoreServerMain.class.getClassLoader().getResourceAsStream(classResource)) {
            if (in == null) {
                throw new IllegalStateException("Missing compiled class resource: " + classResource);
            }
            jos.putNextEntry(new JarEntry(classResource));
            in.transferTo(jos);
            jos.closeEntry();
        }
        return targetJar.toAbsolutePath().normalize();
    }

    private static String readBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void respond(HttpExchange ex, int status, String branch, String jsonBody) throws IOException {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        if (branch != null) {
            ex.getResponseHeaders().set(HEADER_EXECUTION_BRANCH, branch);
        }
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String escJson(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
