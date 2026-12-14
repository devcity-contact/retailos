package com.devcity.retailos.platform.database;

import com.devcity.retailos.platform.web.RequestContext;
import jakarta.persistence.EntityManagerFactory;
import java.util.UUID;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sets the shop for row-level security at the start of every transaction (TNT-02, INV-01): {@code
 * set_config('app.tenant_id', …, true)} on the transaction's connection, from the {@link
 * RequestContext} in place: the signed-in user's shop in a request, the shop a job runs for in
 * {@code TenantJobRunner}.
 *
 * <p>JPA and {@code JdbcClient} share the transaction's connection, so both see the same shop.
 * {@code true} makes the setting last only until the transaction ends, so a pooled connection never
 * carries one shop's tenant into another's work. Without a tenant it is set to an empty string,
 * which every policy reads as no tenant: such a transaction sees no shop's rows and can't write
 * any. Work outside a transaction gets no tenant at all, and fails closed in the same way.
 */
public class TenantTransactionManager extends JpaTransactionManager {

  // JpaTransactionManager is Serializable; this one is never serialised.
  private static final long serialVersionUID = 1L;

  public TenantTransactionManager(EntityManagerFactory entityManagerFactory) {
    super(entityManagerFactory);
  }

  @Override
  protected void doBegin(Object transaction, TransactionDefinition definition) {
    super.doBegin(transaction, definition);
    String tenant =
        RequestContext.current().map(RequestContext::tenantId).map(UUID::toString).orElse("");
    EntityManagerHolder holder =
        (EntityManagerHolder)
            TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
    holder
        .getEntityManager()
        .createNativeQuery("select set_config('app.tenant_id', :tenant, true)")
        .setParameter("tenant", tenant)
        .getSingleResult();
  }
}
