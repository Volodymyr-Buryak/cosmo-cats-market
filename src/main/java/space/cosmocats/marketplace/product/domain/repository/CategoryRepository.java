package space.cosmocats.marketplace.product.domain.repository;

import java.util.List;
import java.util.UUID;
import java.util.Optional;
import space.cosmocats.marketplace.product.domain.model.Category;

public interface CategoryRepository {
    void lockForMutation();
    List<Category> findAll();
    boolean deleteById(UUID id);
    Category create(Category category);
    Optional<Category> findById(UUID id);
    Optional<Category> findByName(String name);
    Optional<Category> update(Category category);
    boolean existsByNameAndIdNot(String name, UUID id);
}
