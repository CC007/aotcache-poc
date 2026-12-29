package com.example.aotcache.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class PriceQuoteRequestTest {
    @Test
    void itemsAreAnImmutableSnapshotThatPreservesNullForValidation() {
        var items = new ArrayList<QuoteItemRequest>();
        items.add(null);
        var request = new PriceQuoteRequest(null, null, null, items);

        items.clear();

        assertThat(request.items()).containsExactly((QuoteItemRequest) null);
        assertThatThrownBy(() -> request.items().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
