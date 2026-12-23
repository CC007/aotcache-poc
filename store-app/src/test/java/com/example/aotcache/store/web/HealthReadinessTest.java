package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.HEALTH;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.store.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.datasource.url=jdbc:h2:mem:readiness_only;DB_CLOSE_DELAY=-1",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
class HealthReadinessTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ProductRepository productRepository;

    @Test
    void reportsReadyMetadataAgainstAnUnseededInMemoryDatabase() {
        assertThat(productRepository.count()).isZero();

        var response = restTemplate.getForEntity(HEALTH, HealthMetadataResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var body = requireNonNull(response.getBody());
        assertThat(body.status()).isEqualTo("UP");
        assertThat(body.startupEpochMillis()).isPositive();
        assertThat(body.readyEpochMillis()).isGreaterThanOrEqualTo(body.startupEpochMillis());
        assertThat(body.javaVersion()).isNotBlank();
        assertThat(body.databaseUrl()).startsWith("jdbc:h2:mem:readiness_only");
        assertThat(body.databaseDriver()).isEqualTo("org.h2.Driver");
        assertThat(body.jvmAotArguments()).isNotNull();
    }
}
