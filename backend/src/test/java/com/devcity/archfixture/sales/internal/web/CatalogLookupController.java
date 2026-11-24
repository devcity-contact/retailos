package com.devcity.archfixture.sales.internal.web;

import com.devcity.archfixture.catalog.CatalogApi;
import org.springframework.web.bind.annotation.RestController;

/** Bad (other-modules-only-from-services): a controller calling another module's Api. */
@RestController
public class CatalogLookupController {

    private final CatalogApi catalog;

    public CatalogLookupController(CatalogApi catalog) {
        this.catalog = catalog;
    }

    public String name(String sku) {
        return catalog.name(sku);
    }
}
