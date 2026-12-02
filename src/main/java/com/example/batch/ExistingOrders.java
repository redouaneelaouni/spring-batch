package com.example.batch;

/** Port de lecture pour la détection de doublons (facile à simuler en test unitaire). */
@FunctionalInterface
public interface ExistingOrders {
    boolean exists(long orderId);
}
