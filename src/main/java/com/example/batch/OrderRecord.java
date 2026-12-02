package com.example.batch;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Commande validée, prête à être insérée. */
public record OrderRecord(long orderId, String customerId, BigDecimal amount, String status, LocalDate orderDate) { }
