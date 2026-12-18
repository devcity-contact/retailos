package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.platform.id.Ids;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.Billing;
import com.devcity.retailos.tenancy.internal.repository.BranchRepository;
import com.devcity.retailos.tenancy.internal.repository.TenantRepository;
import com.devcity.retailos.tenancy.spi.ShopOwners;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sign-up (BIZ-01, ../Doc/endpoints.html): a new shop, its reference data, its first branch and its
 * owner, in one transaction run as the new shop, so row-level security checks every row (INV-01).
 * The owner, from {@link ShopOwners}, can't sign in until they open the link e-mailed once the shop
 * is committed.
 */
@Service
public class SignUpService {

  /** The first branch's code when the form leaves it out: part of every receipt number (INV-06). */
  static final String FIRST_BRANCH_CODE = "MAIN";

  private static final Logger log = LoggerFactory.getLogger(SignUpService.class);

  private final TenantRepository tenants;
  private final BranchRepository branches;
  private final ShopOwners owners;
  private final AuditApi audit;
  private final BusinessCalendar calendar;
  private final TransactionTemplate transactions;

  public SignUpService(
      TenantRepository tenants,
      BranchRepository branches,
      ShopOwners owners,
      AuditApi audit,
      BusinessCalendar calendar,
      PlatformTransactionManager transactionManager) {
    this.calendar = calendar;
    this.tenants = tenants;
    this.branches = branches;
    this.owners = owners;
    this.audit = audit;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  /** What the sign-up form gives. */
  public record SignUp(
      String businessName,
      String ownerName,
      String email,
      String password,
      String branchName,
      String branchCode) {

    @Override
    public String toString() {
      return "SignUp[***]";
    }
  }

  /**
   * Creates the shop and e-mails its owner a link to confirm their address.
   *
   * @param language the e-mail's language
   * @return the new shop's id
   * @throws com.devcity.retailos.platform.error.InvalidRequestException {@code VAL-001}: an e-mail
   *     address another account has, or a password the policy refuses; nothing is created
   */
  public UUID signUp(SignUp form, Locale language) {
    UUID tenantId = Ids.newId();
    String code =
        form.branchCode() == null || form.branchCode().isBlank()
            ? FIRST_BRANCH_CODE
            : form.branchCode().strip();
    RequestContext asNewShop =
        RequestContext.current()
            .orElseGet(() -> RequestContext.forBackgroundWork(tenantId))
            .signedIn(tenantId, null, null);
    UUID ownerId =
        asNewShop.call(() ->
            transactions.execute(status -> {
              // The trial ends 30 days from today, in the business time zone, the new shop's own.
              tenants.create(form.businessName().strip(), Billing.trialEnd(calendar.today()));
              tenants.seedReferenceData();
              UUID branchId =
                  branches.createBranch(code, form.branchName().strip(), null, null, null);
              UUID owner =
                  owners.addOwner(form.ownerName().strip(), form.email().strip(), form.password());
              audit.record(
                  AuditEntry.of("tenant.created", "tenant", tenantId)
                      .after(Map.of("branchId", branchId, "branchCode", code, "ownerId", owner))
                      .by(owner));
              return owner;
            }));
    owners.sendEmailConfirmation(tenantId, ownerId, language);
    log.info("Signed up tenant {} with owner {}", tenantId, ownerId);
    return tenantId;
  }

  /**
   * Confirms the new owner's e-mail address with the token from the link.
   *
   * @throws com.devcity.retailos.platform.error.DomainException {@code AUTH-009} for a link that is
   *     unknown, used, replaced or expired
   */
  public void confirmEmail(String token) {
    owners.confirmEmail(token);
  }
}
