// com/app/modules/cart/scheduler/CartReservationScheduler.java
package com.app.modules.cart.scheduler;

import com.app.modules.cart.entity.Cart;
import com.app.modules.cart.entity.CartItem;
import com.app.modules.cart.repository.CartItemRepo;
import com.app.modules.cart.repository.CartRepo;
import com.app.modules.product.entity.Product;
import com.app.modules.product.repository.ProductRepo;
import jakarta.transaction.Transactional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@Transactional
public class CartReservationScheduler {

    private final CartItemRepo cartItemRepo;
    private final ProductRepo productRepo;
    private final CartRepo cartRepo;

    public CartReservationScheduler(CartItemRepo cartItemRepo, ProductRepo productRepo, CartRepo cartRepo) {
        this.cartItemRepo = cartItemRepo;
        this.productRepo = productRepo;
        this.cartRepo = cartRepo;
    }

    @Scheduled(cron = "0 */20 * * * *")
    public void releaseExpiredReservations() {
        // Release stock reservations older than 2 days (abandoned carts)
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(20);
        List<CartItem> expired = cartItemRepo.findExpiredReservations(cutoff);

        for (CartItem item : expired) {
            Product product = item.getProduct();
            Cart cart = item.getCart();

            if (product != null) {
                product.setReservedQuantity(
                        Math.max(0, product.getReservedQuantity() - item.getQuantity())
                );
                productRepo.save(product);
            }

            cart.getCartItems().remove(item);
            cartItemRepo.delete(item);

            double fresh = cart.getCartItems().stream()
                    .mapToDouble(i -> i.getProductPrice() * i.getQuantity())
                    .sum();
            cart.setTotalPrice(Math.max(0, fresh));
            cartRepo.save(cart);
        }
    }
}