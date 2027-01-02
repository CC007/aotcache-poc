package com.example.aotcache.store.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.aotcache.contract.ContractJson;
import com.example.aotcache.contract.CustomerTier;
import com.example.aotcache.contract.PriceQuoteRequest;
import com.example.aotcache.contract.QuoteItemRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PricingRequestValidationTest {
    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @Test
    void acceptsRepresentativeAndBoundaryRequests() {
        var minimal = new PriceQuoteRequest(null, null, null, List.of(new QuoteItemRequest("SKU", 1)));
        var workload = new PriceQuoteRequest("cust-vip-42", CustomerTier.VIP, "FLASH10", List.of(
                new QuoteItemRequest("SKU-HOT-001", 6), new QuoteItemRequest("SKU-HOT-002", 10)));
        var maxQuantity = new PriceQuoteRequest(" ", null, " ",
                List.of(new QuoteItemRequest(" SKU ", Integer.MAX_VALUE)));

        assertThat(validator.validate(minimal)).isEmpty();
        assertThat(validator.validate(workload)).isEmpty();
        assertThat(validator.validate(maxQuantity)).isEmpty();
    }

    @Test
    void rejectsNullOrEmptyItems() {
        var nullItems = new PriceQuoteRequest(null, null, null, null);
        var emptyItems = new PriceQuoteRequest(null, null, null, List.of());

        assertThat(paths(nullItems)).containsExactly("items");
        assertThat(paths(emptyItems)).containsExactly("items");
    }

    @Test
    void rejectsNullElementAtItsIndex() {
        var items = new ArrayList<QuoteItemRequest>();
        items.add(new QuoteItemRequest("SKU", 1));
        items.add(null);
        var request = new PriceQuoteRequest(null, null, null, items);

        assertThat(paths(request)).containsExactly("items[1].<list element>");
    }

    @Test
    void cascadesIntoEachItem() {
        var request = new PriceQuoteRequest(null, null, null, List.of(
                new QuoteItemRequest("SKU", 1), new QuoteItemRequest(" ", 0)));

        assertThat(paths(request)).containsExactlyInAnyOrder("items[1].sku", "items[1].quantity");
    }

    @Test
    void rejectsNullSku() {
        var request = new PriceQuoteRequest(null, null, null, List.of(new QuoteItemRequest(null, 1)));

        assertThat(paths(request)).containsExactly("items[0].sku");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t\n"})
    void rejectsBlankSku(String sku) {
        var request = new PriceQuoteRequest(null, null, null, List.of(new QuoteItemRequest(sku, 1)));

        assertThat(paths(request)).containsExactly("items[0].sku");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void rejectsNonPositiveQuantity(int quantity) {
        var request = new PriceQuoteRequest(null, null, null, List.of(new QuoteItemRequest("SKU", quantity)));

        assertThat(paths(request)).containsExactly("items[0].quantity");
    }

    @Test
    void validatesRoundTrippedInvalidNestedItems() throws Exception {
        var mapper = ContractJson.mapper();
        var invalid = mapper.readValue("{\"items\":[null,{\"sku\":\"\",\"quantity\":0}]}",
                PriceQuoteRequest.class);
        var copy = mapper.readValue(mapper.writeValueAsString(invalid), PriceQuoteRequest.class);

        assertThat(copy).isEqualTo(invalid);
        assertThat(paths(copy)).containsExactlyInAnyOrder(
                "items[0].<list element>", "items[1].sku", "items[1].quantity");
    }

    @Test
    void validatesRoundTrippedValidRequest() throws Exception {
        var mapper = ContractJson.mapper();
        var valid = new PriceQuoteRequest(null, CustomerTier.PLATINUM, null,
                List.of(new QuoteItemRequest("SKU", 1)));
        var copy = mapper.readValue(mapper.writeValueAsString(valid), PriceQuoteRequest.class);

        assertThat(copy).isEqualTo(valid);
        assertThat(validator.validate(copy)).isEmpty();
    }

    @Test
    void validatesDeserializedWorkloadWithOptionalFieldsOmitted() throws Exception {
        var request = ContractJson.mapper().readValue(
                "{\"items\":[{\"sku\":\"SKU-HOT-001\",\"quantity\":5}]}", PriceQuoteRequest.class);

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void rejectsDeserializedItemWithMissingQuantity() throws Exception {
        var request = ContractJson.mapper().readValue(
                "{\"items\":[{\"sku\":\"SKU-HOT-001\"}]}", PriceQuoteRequest.class);

        assertThat(paths(request)).containsExactly("items[0].quantity");
    }

    private static List<String> paths(PriceQuoteRequest request) {
        return validator.validate(request).stream()
                .map(ConstraintViolation::getPropertyPath)
                .map(Object::toString)
                .toList();
    }
}
