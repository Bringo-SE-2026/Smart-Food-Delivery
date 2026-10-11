package org.example.fooddelivery.service.strategy;

public interface PricingStrategy {
    double calculateFinalPrice(double baseTotal, double deliveryDistance);
}
