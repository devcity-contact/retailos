package com.devcity.archfixture.sales.internal.web;

import com.devcity.archfixture.sales.internal.repository.SaleRepository;
import org.springframework.web.bind.annotation.RestController;

/** Bad (web-skips-no-layer): a controller calling a repository directly. */
@RestController
public class SaleController {

    private final SaleRepository repository;

    public SaleController(SaleRepository repository) {
        this.repository = repository;
    }

    public int count() {
        return repository.count();
    }
}
