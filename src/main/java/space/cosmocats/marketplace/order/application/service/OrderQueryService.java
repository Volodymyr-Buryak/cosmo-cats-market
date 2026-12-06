package space.cosmocats.marketplace.order.application.service;

import java.util.List;
import java.util.UUID;
import space.cosmocats.marketplace.order.domain.model.Order;

public interface OrderQueryService {
    List<Order> getOrders();
    Order getOrder(UUID id);
}
