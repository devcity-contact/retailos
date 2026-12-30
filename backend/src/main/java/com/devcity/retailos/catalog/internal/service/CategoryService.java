package com.devcity.retailos.catalog.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.catalog.internal.model.Category;
import com.devcity.retailos.catalog.internal.repository.CategoryRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.ExpectedVersion;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's category tree (CATL-01, screen A-22): two levels, a top-level category and its
 * subcategories, each in its place among its siblings, which is the order of the register's
 * category buttons. Categories are archived, never deleted, so products keep theirs. Every change
 * is audited. Who may do it is checked on the endpoints with {@code @PreAuthorize}.
 */
@Service
public class CategoryService {

  private final CategoryRepository categories;
  private final AuditApi audit;
  private final Clock clock;

  public CategoryService(CategoryRepository categories, AuditApi audit, Clock clock) {
    this.categories = categories;
    this.audit = audit;
    this.clock = clock;
  }

  /**
   * The tree in display order: each top-level category, then its subcategories.
   *
   * @param archived whether to include archived ones
   */
  @Transactional(readOnly = true)
  public List<Category> tree(boolean archived) {
    List<Category> all =
        categories.findAllByOrderBySortOrderAscNameAsc().stream()
            .filter(c -> archived || !c.isArchived())
            .toList();
    Map<UUID, List<Category>> children = new LinkedHashMap<>();
    all.stream()
        .filter(c -> c.getParentId() != null)
        .forEach(c -> children.computeIfAbsent(c.getParentId(), k -> new ArrayList<>()).add(c));
    List<Category> ordered = new ArrayList<>();
    for (Category top : all) {
      if (top.getParentId() == null) {
        ordered.add(top);
        ordered.addAll(children.getOrDefault(top.getId(), List.of()));
      }
    }
    return ordered;
  }

  /**
   * Adds a category at the end of its siblings.
   *
   * @param parent a top-level category to put it under, or {@code null} for a top-level one
   * @throws InvalidRequestException {@code NAME_TAKEN} on {@code name}, {@code INVALID} on {@code
   *     parentId}
   */
  @Transactional
  public Category add(String name, UUID parent, String colour) {
    checkParent(parent, null);
    List<Category> siblings = categories.children(parent);
    checkName(name, siblings, null);
    Category made = save(new Category(parent, name, colour, nextPlace(siblings)));
    audit.record(AuditEntry.of("category.created", "category", made.getId()).after(state(made)));
    return made;
  }

  /**
   * Renames, recolours, moves, archives or restores a category. A move puts it at the end of its
   * new siblings.
   *
   * @throws DomainException {@code 404 REQ-001}, {@code 412 REQ-006}
   * @throws InvalidRequestException {@code NAME_TAKEN} on {@code name}, {@code INVALID} or {@code
   *     HAS_SUBCATEGORIES} on {@code parentId}, {@code HAS_SUBCATEGORIES} or {@code INVALID} on
   *     {@code archived}
   */
  @Transactional
  public Category change(
      UUID id,
      ExpectedVersion expected,
      String name,
      UUID parent,
      String colour,
      boolean archived) {
    Category category = find(id);
    expected.check(category.getVersion());
    Map<String, Object> before = state(category);
    boolean moves = !Objects.equals(parent, category.getParentId());
    if (moves) {
      checkParent(parent, category);
    }
    List<Category> siblings = categories.children(parent);
    checkName(name, siblings, category);
    if (archived && !category.isArchived() && categories.existsByParentIdAndArchivedAtIsNull(id)) {
      throw new InvalidRequestException("archived", InvalidField.HAS_SUBCATEGORIES);
    }
    if (!archived && category.isArchived() && parent != null && find(parent).isArchived()) {
      throw new InvalidRequestException("archived", InvalidField.INVALID);
    }
    category.rename(name);
    category.paint(colour);
    if (moves) {
      category.moveTo(parent, nextPlace(siblings));
    }
    if (archived) {
      category.archive(clock.instant());
    } else {
      category.restore();
    }
    Category changed = save(category);
    audit.record(
        AuditEntry.of("category.changed", "category", id).before(before).after(state(changed)));
    return changed;
  }

  /**
   * Puts the active categories under one parent in a new order; archived ones keep their place.
   *
   * @param ids every active category under {@code parent}, each once, in the new order
   * @throws InvalidRequestException {@code INVALID} on {@code ids} when they aren't exactly those,
   *     as when someone else added or moved one: read the tree again
   */
  @Transactional
  public void reorder(UUID parent, List<UUID> ids) {
    List<Category> active =
        categories.children(parent).stream().filter(c -> !c.isArchived()).toList();
    if (ids.size() != active.size()
        || !new HashSet<>(ids)
            .equals(new HashSet<>(active.stream().map(Category::getId).toList()))) {
      throw new InvalidRequestException("ids", InvalidField.INVALID);
    }
    Map<UUID, Category> byId = new LinkedHashMap<>();
    active.forEach(c -> byId.put(c.getId(), c));
    List<String> before = active.stream().map(Category::getName).toList();
    for (int place = 0; place < ids.size(); place++) {
      Category category = byId.get(ids.get(place));
      if (category.getSortOrder() != place) {
        category.placeAt(place);
      }
    }
    categories.flush();
    List<String> after = ids.stream().map(id -> byId.get(id).getName()).toList();
    if (!before.equals(after)) {
      audit.record(
          AuditEntry.of("category.reordered", "category", parent)
              .before(Map.of("order", before))
              .after(Map.of("order", after)));
    }
  }

  private Category find(UUID id) {
    return categories.findById(id).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  /** A parent is an active top-level category, and only a category without children can move. */
  private void checkParent(UUID parent, Category moving) {
    if (parent == null) {
      return;
    }
    Category found = categories.findById(parent).orElse(null);
    if (found == null
        || found.isArchived()
        || found.getParentId() != null
        || (moving != null && moving.getId().equals(parent))) {
      throw new InvalidRequestException("parentId", InvalidField.INVALID);
    }
    if (moving != null && categories.existsByParentId(moving.getId())) {
      throw new InvalidRequestException("parentId", InvalidField.HAS_SUBCATEGORIES);
    }
  }

  /**
   * Names are unique among siblings, whatever the case, archived ones included (the table's key).
   */
  private static void checkName(String name, List<Category> siblings, Category self) {
    String wanted = name.strip().toLowerCase(Locale.ROOT);
    boolean taken =
        siblings.stream()
            .filter(c -> self == null || !c.getId().equals(self.getId()))
            .anyMatch(c -> c.getName().toLowerCase(Locale.ROOT).equals(wanted));
    if (taken) {
      throw new InvalidRequestException("name", InvalidField.NAME_TAKEN);
    }
  }

  private static int nextPlace(List<Category> siblings) {
    return siblings.stream().mapToInt(Category::getSortOrder).max().orElse(-1) + 1;
  }

  private Category save(Category category) {
    try {
      return categories.saveAndFlush(category);
    } catch (DataIntegrityViolationException e) {
      throw new InvalidRequestException("name", InvalidField.NAME_TAKEN);
    }
  }

  private static Map<String, Object> state(Category category) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("name", category.getName());
    state.put("parentId", category.getParentId() == null ? "" : category.getParentId().toString());
    state.put("colour", category.getColour() == null ? "" : category.getColour());
    state.put("archived", category.isArchived());
    return state;
  }
}
