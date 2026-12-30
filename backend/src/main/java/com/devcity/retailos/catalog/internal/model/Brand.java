package com.devcity.retailos.catalog.internal.model;

import com.devcity.retailos.platform.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

/**
 * Who makes a product, for filters and reports (dd:brand, A-22). The persistence example for master
 * data (DB-12): a JPA entity that extends {@link TenantEntity}, maps its own columns and changes
 * only through methods that keep its rules.
 *
 * <p>A brand with products is archived, never deleted.
 */
@Entity
@Table(name = "brand")
public class Brand extends TenantEntity {

  @Column(name = "name", nullable = false)
  private String name;

  @Column(name = "archived_at", columnDefinition = "timestamptz")
  private Instant archivedAt;

  /** For Hibernate. */
  protected Brand() {}

  public Brand(String name) {
    this.name = checkedName(name);
  }

  public String getName() {
    return name;
  }

  public Instant getArchivedAt() {
    return archivedAt;
  }

  public boolean isArchived() {
    return archivedAt != null;
  }

  public void rename(String newName) {
    this.name = checkedName(newName);
  }

  /**
   * Hides the brand from lists and pickers; its products keep it. Archiving twice keeps the first
   * time.
   */
  public void archive(Instant at) {
    if (archivedAt == null) {
      archivedAt = Objects.requireNonNull(at, "at");
    }
  }

  /** Shows it in lists and pickers again. */
  public void restore() {
    archivedAt = null;
  }

  private static String checkedName(String name) {
    String trimmed = Objects.requireNonNull(name, "name").strip();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException("A brand needs a name");
    }
    return trimmed;
  }
}
