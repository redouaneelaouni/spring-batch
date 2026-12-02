package com.example.batch;

/** Ligne brute : tout est en String pour que la validation (et le motif de rejet) soit métier, pas technique. */
public record OrderInput(int lineNumber, String rawLine, String orderId, String customerId,
                         String amount, String status, String orderDate) { }
