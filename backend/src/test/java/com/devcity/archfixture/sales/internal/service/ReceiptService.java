package com.devcity.archfixture.sales.internal.service;

import com.devcity.archfixture.sales.internal.repository.SaleRepository;
import org.springframework.beans.factory.annotation.Autowired;

/** Bad (no-field-injection, no-setter-injection): dependencies not through the constructor. */
public class ReceiptService {

    @Autowired
    private SaleRepository repository;

    private Object printer;

    @Autowired
    public void setPrinter(Object printer) {
        this.printer = printer;
    }
}
