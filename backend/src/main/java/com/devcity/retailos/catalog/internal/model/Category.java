package com.devcity.retailos.catalog.internal.model;

import com.devcity.retailos.platform.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A group of products, and a category button on the register (dd:category, CATL-01, screen A-22).
 * The tree has two levels: a top-level category and its subcategories. {@code sortOrder} is its
 * place among its siblings, which is the order of the register's buttons; {@code colour} is the
 * button's.
 *
 * <p>A category with products is archived, never deleted: its products keep it.
 */
@Entity
@Table(name = "category")
public class Category extends TenantEntity {

  /** A colour like {@code #1E88E5}, as the table's check allows. */
  public static final Pattern COLOUR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

  @Column(name = "parent_id")
  private UUID parentId;

  @Column(name = "name", nullable = false)
  private String name;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(name = "colour")
  private String colour;

  @Column(name = "archived_at", columnDefinition = "timestamptz")
  private Instant archivedAt;

  /** For Hibernate. */
  protected Category() {}

  public Category(UUID parentId, String name, String colour, int sortOrder) {
    this.parentId = parentId;
    this.name = checkedName(name);
    this.colour = checkedColour(colour);
    this.sortOrder = sortOrder;
  }

  public UUID getParentId() {
    return parentId;
  }

  public String getName() {
    return name;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public String getColour() {
    return colour;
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

  public void paint(String newColour) {
    this.colour = checkedColour(newColour);
  }

  /** Puts it under another parent, or at the top for {@code null}, in the given place there. */
  public void moveTo(UUID newParent, int place) {
    if (getId().equals(newParent)) {
      throw new IllegalArgumentException("A category can't be its own parent");
    }
    this.parentId = newParent;
    this.sortOrder = place;
  }

  public void placeAt(int place) {
    this.sortOrder = place;
  }

  /** Hides it from lists, pickers and the register; archiving twice keeps the first time. */
  public void archive(Instant at) {
    if (archivedAt == null) {
      archivedAt = Objects.requireNonNull(at, "at");
    }
  }

  public void restore() {
    archivedAt = null;
  }

  private static String checkedName(String name) {
    String trimmed = Objects.requireNonNull(name, "name").strip();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException("A category needs a name");
    }
    return trimmed;
  }

  private static String checkedColour(String colour) {
    if (colour == null || colour.isBlank()) {
      return null;
    }
    String trimmed = colour.strip();
    if (!COLOUR.matcher(trimmed).matches()) {
      throw new IllegalArgumentException("A colour is like #1E88E5");
    }
    return trimmed.toUpperCase(Locale.ROOT);
  }
}
