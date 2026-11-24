package com.devcity.archfixture.sales.internal.repository;

import com.devcity.archfixture.sales.internal.service.SaleService;

/** Bad (repository-calls-no-upper-layer): a repository calling a service. */
public class HeldBillRepository {

    public int save(SaleService sales) {
        return sales.available("sku");
    }
}
