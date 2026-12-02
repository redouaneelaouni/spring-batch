package com.example.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Set;

import org.junit.jupiter.api.Test;

class OrderProcessorTest {

    private final Set<Long> inDb = Set.of(1001L);
    private final OrderProcessor processor = new OrderProcessor(inDb::contains);

    private static OrderInput line(String id, String amount, String status, String date) {
        return new OrderInput(2, id + ",C,x", id, "C001", amount, status, date);
    }

    @Test
    void valid_line_is_converted() {
        OrderRecord r = processor.process(line("1002", "85.00", "PENDING", "2026-11-11"));
        assertThat(r.orderId()).isEqualTo(1002L);
        assertThat(r.amount()).isEqualByComparingTo(new BigDecimal("85.00"));
    }

    @Test
    void negative_amount_is_rejected() {
        assertThatThrownBy(() -> processor.process(line("1003", "-20.00", "PAID", "2026-11-11")))
                .isInstanceOfSatisfying(RejectedOrderException.class, e -> assertThat(e.code()).isEqualTo("NON_POSITIVE_AMOUNT"));
    }

    @Test
    void zero_amount_is_rejected() {
        assertThatThrownBy(() -> processor.process(line("1007", "0", "PAID", "2026-11-12")))
                .isInstanceOfSatisfying(RejectedOrderException.class, e -> assertThat(e.code()).isEqualTo("NON_POSITIVE_AMOUNT"));
    }

    @Test
    void invalid_date_is_rejected() {
        assertThatThrownBy(() -> processor.process(line("1005", "300.00", "PAID", "invalid-date")))
                .isInstanceOfSatisfying(RejectedOrderException.class, e -> assertThat(e.code()).isEqualTo("INVALID_DATE"));
    }

    @Test
    void cancelled_is_filtered_not_rejected() {
        assertThat(processor.process(line("1004", "200.00", "CANCELLED", "2026-11-12"))).isNull();
    }

    @Test
    void duplicate_is_rejected() {
        assertThatThrownBy(() -> processor.process(line("1001", "120.50", "PAID", "2026-11-10")))
                .isInstanceOfSatisfying(RejectedOrderException.class, e -> assertThat(e.code()).isEqualTo("DUPLICATE_ORDER_ID"));
    }
}
