package com.devcity.archfixture.sales.events;

/** Bad (events-are-records): events must be records. */
public class SaleCompleted {

    public final String saleId;

    public SaleCompleted(String saleId) {
        this.saleId = saleId;
    }
}
