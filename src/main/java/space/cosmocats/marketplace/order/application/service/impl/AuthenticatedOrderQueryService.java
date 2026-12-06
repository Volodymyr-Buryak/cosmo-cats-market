package space.cosmocats.marketplace.order.application.service.impl;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import space.cosmocats.marketplace.order.domain.model.Order;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import space.cosmocats.marketplace.auth.application.CurrentBuyerService;
import space.cosmocats.marketplace.order.application.service.OrderService;
import space.cosmocats.marketplace.order.application.service.OrderQueryService;

@Service
@Profile("!no-auth")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('USER', 'ADMIN')")
public class AuthenticatedOrderQueryService implements OrderQueryService {

    private final OrderService orders;
    private final CurrentBuyerService currentBuyer;

    @Override
    public List<Order> getOrders() {
        return (hasAdminRole()) ? orders.getAllOrders() : orders.getOrdersByBuyerId(currentBuyer.requireBuyerId());
    }

    @Override
    public Order getOrder(UUID id) {
        return (hasAdminRole())
                ? orders.getOrderById(id)
                : orders.getOrderByIdForBuyer(id, currentBuyer.requireBuyerId());
    }

    private boolean hasAdminRole() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return (authentication != null)
                && (authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority())));
    }
}
