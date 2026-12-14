package com.devcity.retailos.platform.persistence;

import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

/**
 * Fills in a {@link TenantEntity}'s shop and audit columns from the {@link RequestContext}: the
 * shop and the user on insert, the user on every update, with the time from {@link
 * BusinessCalendar} (INV-15). Hibernate creates it through Spring, so the calendar is injected.
 *
 * <p>Saving outside a shop's context is a bug, so it fails instead of writing a row with no shop.
 * Row-level security would refuse the row anyway (INV-01); this says why.
 */
public class TenantEntityListener {

  private final BusinessCalendar calendar;

  public TenantEntityListener(BusinessCalendar calendar) {
    this.calendar = calendar;
  }

  @PrePersist
  void beforeInsert(TenantEntity entity) {
    RequestContext context = shopContext(entity);
    entity.created(context.tenantId(), calendar.now(), context.userId());
  }

  @PreUpdate
  void beforeUpdate(TenantEntity entity) {
    entity.updated(calendar.now(), shopContext(entity).userId());
  }

  private static RequestContext shopContext(TenantEntity entity) {
    return RequestContext.current()
        .filter(context -> context.tenantId() != null)
        .orElseThrow(() ->
            new IllegalStateException(
                "Can't save "
                    + entity.getClass().getSimpleName()
                    + " without a shop: save it while serving a signed-in request, or in a job's"
                    + " work for one shop (TenantJobRunner)"));
  }
}
