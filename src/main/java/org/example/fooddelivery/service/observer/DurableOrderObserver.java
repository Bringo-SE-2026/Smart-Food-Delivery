package org.example.fooddelivery.service.observer;

/** Built-in notification observers whose immutable output is enlisted by OrderRepository.
 * Other OrderObservers remain isolated, post-persistence callbacks and are never replayed.
 */
public interface DurableOrderObserver extends OrderObserver { }
