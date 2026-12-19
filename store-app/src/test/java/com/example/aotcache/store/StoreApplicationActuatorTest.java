package com.example.aotcache.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.aotcache.store.config.StoreDatabaseProperties;
import com.example.aotcache.store.config.StorePersistenceConfig;
import com.example.aotcache.store.repository.InventoryRepository;
import com.example.aotcache.store.repository.OrderRepository;
import com.example.aotcache.store.repository.ProductRepository;
import com.example.aotcache.store.repository.PromoCodeRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.hibernate.tool.schema.spi.SchemaManagementException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.actuate.context.ShutdownEndpoint;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.datasource.url=jdbc:h2:mem:storeappsmoke;DB_CLOSE_DELAY=-1",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
@SuppressWarnings("NullAway.Init")
class StoreApplicationActuatorTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private PromoCodeRepository promoCodeRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Test
    void registersPersistenceConfigurationDatabasePropertiesAndEmptyUnseededRepositories() {
        assertThat(applicationContext.getBeansOfType(StorePersistenceConfig.class)).hasSize(1);
        assertThat(applicationContext.getBeansOfType(StoreDatabaseProperties.class)).hasSize(1);
        assertThat(productRepository.count()).isZero();
        assertThat(inventoryRepository.count()).isZero();
        assertThat(promoCodeRepository.count()).isZero();
        assertThat(orderRepository.count()).isZero();
    }

    @Test
    void exposesActuatorHealthEndpointWithUpStatus() {
        var healthResponse = restTemplate.getForEntity("/actuator/health", String.class);

        assertThat(healthResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(healthResponse.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void exposesActuatorShutdownBeanAndRejectsHttpGetRequests() {
        assertThat(applicationContext.getBeansOfType(ShutdownEndpoint.class)).hasSize(1);

        var shutdownGet = restTemplate.getForEntity("/actuator/shutdown", String.class);

        assertThat(shutdownGet.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    }

    @Test
    void pureProductionBootDefaultsToDdlValidateAndNeverWipesDatabaseDirectory(@TempDir Path uninitializedDbDir)
            throws IOException {
        var untouchedMarker = uninitializedDbDir.resolve("untouched-on-normal-boot.txt");
        Files.writeString(untouchedMarker, "keep", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new SpringApplicationBuilder(StoreApplication.class)
                        .web(WebApplicationType.NONE)
                        .run("--store.db.dir=" + uninitializedDbDir.toAbsolutePath()))
                .hasRootCauseInstanceOf(SchemaManagementException.class);

        assertThat(Files.exists(untouchedMarker))
                .as("Pure store-app production boot must never delete files in store.db.dir")
                .isTrue();
    }
}
