package com.devcity.retailos.catalog.internal.model;

import com.devcity.retailos.platform.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

/**
 * A unit of measure (dd:unit, CATL-02, screen A-24): one stock is counted in, such as Piece or
 * Kilogram, or a pack such as Box. {@code decimals} is how finely it is counted: 0 for whole
 * pieces, up to 3 for weights to the gram.
 *
 * <p>Past stock and sales are stored in their unit, so a unit in use keeps its decimals, and is
 * archived, never deleted.
 */
@Entity
@Table(name = "unit")
public class Unit extends TenantEntity {

  public static final int MAX_DECIMALS = 3;

  @Column(name = "name", nullable = false)
  private String name;

  @Column(name = "symbol", nullable = false)
  private String symbol;

  @Column(name = "decimals", nullable = false)
  private int decimals;

  @Column(name = "archived_at", columnDefinition = "timestamptz")
  private Instant archivedAt;

  /** For Hibernate. */
  protected Unit() {}

  public Unit(String name, String symbol, int decimals) {
    this.name = checked(name, "name");
    this.symbol = checked(symbol, "symbol");
    this.decimals = checkedDecimals(decimals);
  }

  public String getName() {
    return name;
  }

  public String getSymbol() {
    return symbol;
  }

  public int getDecimals() {
    return decimals;
  }

  public Instant getArchivedAt() {
    return archivedAt;
  }

  public boolean isArchived() {
    return archivedAt != null;
  }

  public void rename(String newName, String newSymbol) {
    this.name = checked(newName, "name");
    this.symbol = checked(newSymbol, "symbol");
  }

  /** Only for a unit not in use: the service checks that first. */
  public void countIn(int newDecimals) {
    this.decimals = checkedDecimals(newDecimals);
  }

  /** Hides it from pickers; what is stored in it keeps it. Archiving twice keeps the first time. */
  public void archive(Instant at) {
    if (archivedAt == null) {
      archivedAt = Objects.requireNonNull(at, "at");
    }
  }

  public void restore() {
    archivedAt = null;
  }

  private static String checked(String text, String what) {
    String trimmed = Objects.requireNonNull(text, what).strip();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException("A unit needs a " + what);
    }
    return trimmed;
  }

  private static int checkedDecimals(int decimals) {
    if (decimals < 0 || decimals > MAX_DECIMALS) {
      throw new IllegalArgumentException("Decimals are 0 to 3");
    }
    return decimals;
  }
}
