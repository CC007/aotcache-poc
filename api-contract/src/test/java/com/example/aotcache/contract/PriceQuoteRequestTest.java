package com.example.aotcache.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class PriceQuoteRequestTest {
    @Test
    void nullLineIsPreservedInAnImmutableSnapshotForValidation() {
        var items = new ArrayList<QuoteItemRequest>();
        items.add(null);
        var request = new PriceQuoteRequest(null, null, null, items);

        items.clear();

        assertThat(request.items()).containsExactly((QuoteItemRequest) null);
        assertThatThrownBy(() -> request.items().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nullItemsAreNormalizedToAnEmptyList() {
        var request = new PriceQuoteRequest(null, null, null, null);

        assertThat(request.items()).isEmpty();
    }

    @Test
    void nullFreeMutableItemsAreAnImmutableSnapshot() {
        var item = new QuoteItemRequest("SKU", 1);
        var items = new ArrayList<>(List.of(item));
        var request = new PriceQuoteRequest(null, null, null, items);

        items.clear();

        assertThat(request.items()).containsExactly(item);
        assertThatThrownBy(() -> request.items().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void unmodifiableViewIsSnapshottedRatherThanTrustedAsImmutable() {
        var item = new QuoteItemRequest("SKU", 1);
        var backing = new ArrayList<>(List.of(item));
        var request = new PriceQuoteRequest(null, null, null, Collections.unmodifiableList(backing));

        backing.clear();

        assertThat(request.items()).containsExactly(item);
    }

    @Test
    void immutableItemsRemainUnmodifiable() {
        var item = new QuoteItemRequest("SKU", 1);
        var items = List.of(item);
        var request = new PriceQuoteRequest(null, null, null, items);

        assertThat(request.items()).containsExactly(item);
        assertThatThrownBy(() -> request.items().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
