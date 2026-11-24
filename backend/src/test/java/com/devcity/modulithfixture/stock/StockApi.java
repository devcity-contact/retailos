package com.devcity.modulithfixture.stock;

/** The fixture's public way into the stock module, which OrderService ignores. */
public interface StockApi {

    int onHand(String sku);
}
