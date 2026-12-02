package com.example.batch;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Set;

import org.springframework.batch.item.ItemProcessor;
import org.springframework.stereotype.Component;

/**
 * Règles métier.
 *  - exception RejectedOrderException  => ligne REJETÉE (skip + trace dans order_rejections)
 *  - retour null                       => ligne FILTRÉE (filterCount, aucune trace d'anomalie)
 * Ordre : validité d'abord (qualité des données), puis filtre CANCELLED, puis doublon.
 */
@Component
public class OrderProcessor implements ItemProcessor<OrderInput, OrderRecord> {

    private static final Set<String> KNOWN_STATUSES = Set.of("PAID", "PENDING", "CANCELLED");
    private final ExistingOrders existingOrders;

    public OrderProcessor(ExistingOrders existingOrders) {
        this.existingOrders = existingOrders;
    }

    @Override
    public OrderRecord process(OrderInput in) {
        long orderId = parseOrderId(in);

        if (isBlank(in.customerId())) {
            throw reject("MISSING_CUSTOMER", "customer_id vide", in);
        }

        BigDecimal amount;
        try {
            amount = new BigDecimal(in.amount().trim());
        } catch (RuntimeException e) {
            throw reject("INVALID_AMOUNT", "Montant illisible : '" + in.amount() + "'", in);
        }
        if (amount.signum() <= 0) {
            throw reject("NON_POSITIVE_AMOUNT", "Montant nul ou négatif : " + amount.toPlainString(), in);
        }

        LocalDate date;
        try {
            date = LocalDate.parse(in.orderDate().trim());
        } catch (DateTimeParseException | NullPointerException e) {
            throw reject("INVALID_DATE", "Date illisible : '" + in.orderDate() + "'", in);
        }

        String status = in.status() == null ? "" : in.status().trim().toUpperCase();
        if (!KNOWN_STATUSES.contains(status)) {
            throw reject("UNKNOWN_STATUS", "Statut inconnu : '" + in.status() + "'", in);
        }
        if ("CANCELLED".equals(status)) {
            return null; // filtrée : décision métier, pas une anomalie
        }

        // Doublon vis-à-vis de ce qui est déjà commité (autre run, chunk précédent, reprise).
        // Filet de sécurité : ON CONFLICT DO NOTHING + contrainte UNIQUE côté writer.
        if (existingOrders.exists(orderId)) {
            throw reject("DUPLICATE_ORDER_ID", "order_id déjà présent : " + orderId, in);
        }
        return new OrderRecord(orderId, in.customerId().trim(), amount.setScale(2, RoundingMode.HALF_UP), status, date);
    }

    private long parseOrderId(OrderInput in) {
        try {
            return Long.parseLong(in.orderId().trim());
        } catch (RuntimeException e) {
            throw reject("INVALID_ORDER_ID", "order_id illisible : '" + in.orderId() + "'", in);
        }
    }

    private static boolean isBlank(String s) { return s == null || s.isBlank(); }

    private static RejectedOrderException reject(String code, String msg, OrderInput in) {
        return new RejectedOrderException(code, msg, in);
    }
}
