package com.devcity.retailos.catalog.internal.service;

import com.devcity.retailos.catalog.events.BarcodeChanged;
import com.devcity.retailos.catalog.events.ProductChanged;
import com.devcity.retailos.catalog.events.SkuChanged;
import com.devcity.retailos.catalog.internal.model.Barcode;
import com.devcity.retailos.catalog.internal.model.Product;
import com.devcity.retailos.catalog.internal.model.Sku;
import com.devcity.retailos.platform.id.Ids;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Publishes the catalog's events (CATL-09), each in the caller's transaction, after the change is
 * flushed so the version is the new one. The shop is the request's (TNT-03).
 */
@Component
class CatalogEvents {

  private final ApplicationEventPublisher publisher;
  private final BusinessCalendar calendar;

  CatalogEvents(ApplicationEventPublisher publisher, BusinessCalendar calendar) {
    this.publisher = publisher;
    this.calendar = calendar;
  }

  void productChanged(Product product) {
    publisher.publishEvent(
        new ProductChanged(
            Ids.newId(), calendar.now(), shop(), product.getId(), product.getVersion()));
  }

  void skuChanged(Sku sku) {
    publisher.publishEvent(
        new SkuChanged(
            Ids.newId(),
            calendar.now(),
            shop(),
            sku.getId(),
            sku.getProductId(),
            sku.getVersion()));
  }

  void barcodeAdded(Barcode barcode, Sku sku) {
    barcodeChanged(barcode, sku, false);
  }

  void barcodeRemoved(Barcode barcode, Sku sku) {
    barcodeChanged(barcode, sku, true);
  }

  private void barcodeChanged(Barcode barcode, Sku sku, boolean removed) {
    publisher.publishEvent(
        new BarcodeChanged(
            Ids.newId(),
            calendar.now(),
            shop(),
            barcode.getId(),
            sku.getId(),
            sku.getProductId(),
            barcode.getCode(),
            removed));
  }

  private static UUID shop() {
    return RequestContext.current().map(RequestContext::tenantId).orElseThrow();
  }
}
