package com.devcity.retailos.platform.persistence;

import com.devcity.retailos.platform.id.Ids;
import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The columns every shop's master-data row has (../Doc/data-model.html#conventions), for a JPA
 * entity to extend (DB-12): a UUIDv7 id made here, so it's known before the insert; {@code
 * tenant_id}, {@code created_*} and {@code updated_*}, filled in from the request or job by {@link
 * TenantEntityListener}; and {@code version} for optimistic locking (CORE-07), which Hibernate
 * checks and raises on every update.
 *
 * <p>Only for master data: facts (sales, movements, the audit log) are appended with {@code
 * JdbcClient} and never updated, so they have no version.
 */
@MappedSuperclass
@EntityListeners(TenantEntityListener.class)
public abstract class TenantEntity {

  @Id
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id = Ids.newId();

  @Column(name = "tenant_id", nullable = false, updatable = false)
  private UUID tenantId;

  @Column(
      name = "created_at",
      nullable = false,
      updatable = false,
      columnDefinition = "timestamptz")
  private Instant createdAt;

  @Column(name = "created_by", updatable = false)
  private UUID createdBy;

  @Column(name = "updated_at", columnDefinition = "timestamptz")
  private Instant updatedAt;

  @Column(name = "updated_by")
  private UUID updatedBy;

  /**
   * Empty until the first insert, which is how Spring Data tells a new entity from a stored one.
   */
  @Version
  @Column(name = "version", nullable = false)
  private Long version;

  public UUID getId() {
    return id;
  }

  public UUID getTenantId() {
    return tenantId;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public UUID getCreatedBy() {
    return createdBy;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public UUID getUpdatedBy() {
    return updatedBy;
  }

  /** For {@code ETag} and {@code If-Match} (CORE-07); empty before the first insert. */
  public Long getVersion() {
    return version;
  }

  void created(UUID tenant, Instant at, UUID by) {
    this.tenantId = tenant;
    this.createdAt = at;
    this.createdBy = by;
  }

  void updated(Instant at, UUID by) {
    this.updatedAt = at;
    this.updatedBy = by;
  }

  @Override
  public boolean equals(Object other) {
    return this == other
        || (other instanceof TenantEntity entity
            && getClass() == entity.getClass()
            && id.equals(entity.id));
  }

  @Override
  public int hashCode() {
    return Objects.hash(getClass(), id);
  }
}
