package com.devcity.archfixture.sales.internal.model;

import com.devcity.archfixture.sales.internal.repository.SaleRepository;

/** Bad (model-calls-no-layer): an entity calling a repository. */
public class SaleLine {

    public int count(SaleRepository repository) {
        return repository.count();
    }
}
