package com.devcity.modulithfixture.orders;

import com.devcity.modulithfixture.stock.internal.StockRepository;

/** Deliberately breaks the rules: reaches into another module's internal package. */
public class OrderService {

    private final StockRepository stock = new StockRepository();

    public int available(String sku) {
        return stock.onHand(sku);
    }
}
