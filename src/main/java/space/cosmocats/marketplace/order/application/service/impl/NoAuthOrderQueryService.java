package space.cosmocats.marketplace.order.application.service.impl;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;
import space.cosmocats.marketplace.order.domain.model.Order;
import space.cosmocats.marketplace.order.application.service.OrderService;
import space.cosmocats.marketplace.order.application.service.OrderQueryService;

@Service
@Profile("no-auth")
@RequiredArgsConstructor
public class NoAuthOrderQueryService implements OrderQueryService {

    private final OrderService orders;

    @Override
    public List<Order> getOrders() {
        return orders.getAllOrders();
    }

    @Override
    public Order getOrder(UUID id) {
        return orders.getOrderById(id);
    }

}
