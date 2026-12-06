package space.cosmocats.marketplace.order.domain.repository;

import java.util.List;
import java.util.UUID;
import java.util.Optional;
import space.cosmocats.marketplace.order.domain.model.Order;
import space.cosmocats.marketplace.order.domain.model.OrderStatus;

public interface OrderRepository {
    List<Order> findAll();
    Order create(Order order);
    boolean deleteById(UUID id);
    Optional<Order> findById(UUID id);
    List<Order> findByBuyerId(UUID buyerId);
    Optional<Order> findByIdForUpdate(UUID id);
    boolean updateStatus(UUID id, OrderStatus status);
    Optional<Order> findByIdAndBuyerId(UUID id, UUID buyerId);
}
