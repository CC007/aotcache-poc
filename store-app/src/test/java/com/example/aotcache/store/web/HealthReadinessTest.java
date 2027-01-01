package com.example.aotcache.store.web;

import static com.example.aotcache.contract.ApiPaths.HEALTH;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.aotcache.contract.HealthMetadataResponse;
import com.example.aotcache.store.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "spring.datasource.url=jdbc:h2:mem:readiness_only;DB_CLOSE_DELAY=-1",
            "spring.jpa.hibernate.ddl-auto=create-drop"
        })
@AutoConfigureMockMvc
class HealthReadinessTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private MockMvc mockMvc;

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
        assertThat(body.startupNanoTime()).isPositive();
        assertThat(body.readyEpochMillis()).isGreaterThanOrEqualTo(body.startupEpochMillis());
        assertThat(body.javaVersion()).startsWith("27");
        assertThat(body.databaseUrl()).startsWith("jdbc:h2:mem:readiness_only");
        assertThat(body.databaseDriver()).isEqualTo("org.h2.Driver");
        assertThat(body.jvmAotArguments()).isNotNull();
    }

    @Test
    void returnsReadinessMetadataAsJson() throws Exception {
        mockMvc.perform(get(HEALTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.databaseDriver").value("org.h2.Driver"))
                .andExpect(jsonPath("$.startupEpochMillis").isNumber())
                .andExpect(jsonPath("$.startupNanoTime").isNumber())
                .andExpect(jsonPath("$.readyEpochMillis").isNumber())
                .andExpect(jsonPath("$.jvmAotArguments").isArray());
    }
}
