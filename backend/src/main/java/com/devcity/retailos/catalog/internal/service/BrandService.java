package com.devcity.retailos.catalog.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.catalog.internal.model.Brand;
import com.devcity.retailos.catalog.internal.repository.BrandRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.ExpectedVersion;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's brands (CATL-01, screen A-22). Names are unique in the shop, whatever the case; a
 * brand is archived, never deleted, so its products keep it. Every change is audited.
 */
@Service
public class BrandService {

  private final BrandRepository brands;
  private final AuditApi audit;
  private final Clock clock;

  public BrandService(BrandRepository brands, AuditApi audit, Clock clock) {
    this.brands = brands;
    this.audit = audit;
    this.clock = clock;
  }

  /**
   * The brands by name.
   *
   * @param archived whether to include archived ones
   */
  @Transactional(readOnly = true)
  public List<Brand> brands(boolean archived) {
    return archived ? brands.findAllByOrderByName() : brands.findByArchivedAtIsNullOrderByName();
  }

  /**
   * @throws InvalidRequestException {@code NAME_TAKEN} on {@code name}
   */
  @Transactional
  public Brand add(String name) {
    checkName(name, null);
    Brand made = save(new Brand(name));
    audit.record(AuditEntry.of("brand.created", "brand", made.getId()).after(state(made)));
    return made;
  }

  /**
   * Renames, archives or restores a brand.
   *
   * @throws DomainException {@code 404 REQ-001}, {@code 412 REQ-006}
   * @throws InvalidRequestException {@code NAME_TAKEN} on {@code name}
   */
  @Transactional
  public Brand change(UUID id, ExpectedVersion expected, String name, boolean archived) {
    Brand brand = brands.findById(id).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    expected.check(brand.getVersion());
    Map<String, Object> before = state(brand);
    checkName(name, id);
    brand.rename(name);
    if (archived) {
      brand.archive(clock.instant());
    } else {
      brand.restore();
    }
    Brand changed = save(brand);
    audit.record(AuditEntry.of("brand.changed", "brand", id).before(before).after(state(changed)));
    return changed;
  }

  private void checkName(String name, UUID self) {
    if (brands.existsByNameIgnoreCaseAndIdNot(name.strip(), self == null ? new UUID(0, 0) : self)) {
      throw new InvalidRequestException("name", InvalidField.NAME_TAKEN);
    }
  }

  private Brand save(Brand brand) {
    try {
      return brands.saveAndFlush(brand);
    } catch (DataIntegrityViolationException e) {
      throw new InvalidRequestException("name", InvalidField.NAME_TAKEN);
    }
  }

  private static Map<String, Object> state(Brand brand) {
    return Map.of("name", brand.getName(), "archived", brand.isArchived());
  }
}
