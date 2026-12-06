package space.cosmocats.marketplace.product.application.service;

import java.util.List;
import java.util.UUID;
import space.cosmocats.marketplace.product.domain.model.Category;

public interface CategoryService {
    void deleteCategory(UUID id);
    List<Category> getAllCategories();
    Category getCategoryById(UUID id);
    Category createCategory(Category category);
    Category updateCategory(Category category);
    java.util.Optional<Category> findCategoryByName(String name);
}
