package com.devcity.archfixture.sales.internal.service;

import com.devcity.archfixture.inventory.internal.service.StockService;

/** Bad (no-other-module-internals): uses inventory's internal StockService instead of an Api. */
public class SaleService {

    private final StockService stock;

    public SaleService(StockService stock) {
        this.stock = stock;
    }

    public int available(String sku) {
        return stock.onHand(sku);
    }
}
