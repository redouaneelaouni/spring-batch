package com.example.batch;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class JdbcExistingOrders implements ExistingOrders {
    private final JdbcTemplate jdbc;

    public JdbcExistingOrders(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public boolean exists(long orderId) {
        Boolean b = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM orders WHERE order_id = ?)", Boolean.class, orderId);
        return Boolean.TRUE.equals(b);
    }
}
