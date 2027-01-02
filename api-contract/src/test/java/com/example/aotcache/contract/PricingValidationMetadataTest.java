package com.example.aotcache.contract;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.lang.reflect.AnnotatedParameterizedType;
import org.junit.jupiter.api.Test;

class PricingValidationMetadataTest {
    @Test
    void itemsRequireANonNullNonEmptyCollection() throws NoSuchFieldException {
        var items = PriceQuoteRequest.class.getDeclaredField("items");

        // NotEmpty rejects both null and empty collections.
        assertThat(items.getAnnotation(NotEmpty.class)).isNotNull();
    }

    @Test
    void itemsRequireNonNullElementsAndCascadeValidation() throws NoSuchFieldException {
        var items = PriceQuoteRequest.class.getDeclaredField("items");
        var listType = (AnnotatedParameterizedType) items.getAnnotatedType();
        var elementType = listType.getAnnotatedActualTypeArguments()[0];

        assertThat(elementType.getAnnotation(NotNull.class)).isNotNull();
        assertThat(elementType.getAnnotation(Valid.class)).isNotNull();
        assertThat(elementType.getType()).isEqualTo(QuoteItemRequest.class);
    }

    @Test
    void skuMustNotBeNullEmptyOrBlank() throws NoSuchFieldException {
        var sku = QuoteItemRequest.class.getDeclaredField("sku");

        assertThat(sku.getAnnotation(NotBlank.class)).isNotNull();
    }

    @Test
    void quantityMustBeStrictlyPositive() throws NoSuchFieldException {
        var quantity = QuoteItemRequest.class.getDeclaredField("quantity");

        assertThat(quantity.getAnnotation(Positive.class)).isNotNull();
    }
}
