package com.finflow.commerce.cart.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Cart domain aggregate, persisted by CartRepository and changed by CartService.
 * One row represents one customer/seller bucket; the API merges buckets into one view.
 * Cart owns item association updates and activity time, while product stock is reserved later by placement. 
 * @Entity enables ORM discovery; 
 * @Table preserves carts and the user/seller unique key. 
 * Removing @Entity loses repository mapping; 
 * omitting @Table would rely on implicit naming and lose the explicit unique constraint definition.
 * @Id identifies rows; IDENTITY delegates inserts to MySQL auto-increment (sequences are an alternative for databases supporting them). 
 * @Version detects conflicting updates rather than blocking readers; removing it permits last-writer-wins updates.
 * Pessimistic locking is an alternative for contested rows, with blocking/deadlock cost.
 * Cascade/orphan removal makes deleting lines persist through this aggregate.
 */
@Entity
@Table(
        name = "carts",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_cart_user_org",
                columnNames = {"customer_user_id", "organisation_id"}
        )
)
public class Cart {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "cart_id")
    private Long cartId; // Database-generated primary key.

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId; // The customer who owns this cart.

    @Column(name = "organisation_id", nullable = false)
    private Long organisationId; // Organisation or tenant to which this cart belongs.

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt; // Updated whenever a cart operation changes its contents.

    @Version
    private Long version; // JPA optimistic-locking version. Hibernate uses this to detect conflicting updates.

    @OneToMany(mappedBy = "cart", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CartItem> items = new ArrayList<>(); // One cart can contain multiple items. Cart owns the lifecycle of its CartItem children.

    protected Cart() { // Required by JPA when loading an existing entity.
    }

    public Cart(Long customerUserId, Long organisationId) { // Application constructor used when creating a new cart.
        this.customerUserId = customerUserId;
        this.organisationId = organisationId;
        this.updatedAt = Instant.now();
    }

    public void upsertItem(Long productId, int quantity) { // Sets the requested quantity for a product. If quantity is zero or negative, the item is removed.
        if (quantity <= 0) {
            removeItem(productId);
            return;
        }

        // Check whether this product is already in the cart.
        Optional<CartItem> existing = items.stream()
                .filter(i -> i.getProductId().equals(productId))
                .findFirst();

        if (existing.isPresent()) {
            // Replace the existing quantity.
            existing.get().setQuantity(quantity);
        } else {
            // Create a new item and connect it to this cart.
            CartItem item = new CartItem(productId, quantity);
            item.setCart(this);
            items.add(item);
        }

        touch();
    }

    // Increases the existing quantity instead of replacing it.
    public void addQuantity(Long productId, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }

        Optional<CartItem> existing = items.stream()
                .filter(i -> i.getProductId().equals(productId))
                .findFirst();

        if (existing.isPresent()) {
            // Example: existing quantity 2 + requested quantity 3 = 5.
            existing.get().setQuantity(existing.get().getQuantity() + quantity);
        } else {
            CartItem item = new CartItem(productId, quantity);
            item.setCart(this);
            items.add(item);
        }

        touch();
    }

    // Removes the product from the cart.
    public void removeItem(Long productId) {
        items.removeIf(i -> i.getProductId().equals(productId));
        touch();
    }

    // Removes every item from the cart.
    public void clearItems() {
        items.clear();
        touch();
    }

    // Updates the cart timestamp after a cart operation.
    private void touch() {
        this.updatedAt = Instant.now();
    }

    public Long getCartId() {
        return cartId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public Long getOrganisationId() {
        return organisationId;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    public List<CartItem> getItems() {
        return items;
    }
}
