package com.devcity.retailos.platform.database;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The application's one transaction manager (DB-12, TNT-02): JPA's, so a transaction covers JPA and
 * {@code JdbcClient} alike, and it sets the shop for row-level security as each transaction starts.
 * See {@link TenantTransactionManager}.
 */
@Configuration(proxyBeanMethods = false)
public class PersistenceConfiguration {

  @Bean
  public PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
    return new TenantTransactionManager(entityManagerFactory);
  }
}
