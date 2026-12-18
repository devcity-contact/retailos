package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.model.HeldRole;
import com.devcity.retailos.iam.internal.model.RoleAssignment;
import com.devcity.retailos.iam.internal.model.UserAccount;
import com.devcity.retailos.iam.internal.model.UserFilter;
import com.devcity.retailos.iam.internal.repository.RefreshTokenRepository;
import com.devcity.retailos.iam.internal.repository.UserRepository;
import com.devcity.retailos.iam.internal.repository.UserRoleRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.paging.Page;
import com.devcity.retailos.platform.paging.PageParams;
import com.devcity.retailos.platform.paging.Sorting;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.PlanLimit;
import com.devcity.retailos.tenancy.TenancyApi;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's people (AUTZ-07, ../Doc/security.html#rbac, screen A-82): listing them, inviting them,
 * changing their name and roles, turning them off and setting their staff PIN.
 *
 * <p>Who sees and changes whom, by {@code user.manage}:
 *
 * <ul>
 *   <li>someone who manages users in every branch sees and changes everyone;
 *   <li>a branch manager sees the people with a role in their branches, and changes the name, PIN
 *       or account of only those who work nowhere else; someone they can't see is {@code 404}, and
 *       one they see but can't change {@code 403 AUTH-003};
 *   <li>roles follow {@link RoleAssignmentService}'s rules, so a branch manager gives and takes
 *       roles only in their branches.
 * </ul>
 *
 * <p>The audit entries come with AUDT-03.
 */
@Service
public class UserService {

  private static final Logger log = LoggerFactory.getLogger(UserService.class);

  /** How a list of people can be sorted: by name, the default. */
  public static final Sorting<UserAccount> SORTING =
      Sorting.of(UserAccount.class)
          .field("fullName", "u.full_name", String.class, UserAccount::fullName)
          .tieBreaker("id", "u.id", UUID.class, UserAccount::id)
          .defaultSort("fullName");

  private final UserRepository users;
  private final UserRoleRepository userRoles;
  private final RoleAssignmentService assignments;
  private final AccessService access;
  private final InvitationService invitations;
  private final PinService pins;
  private final TokenVersions tokenVersions;
  private final RefreshTokenRepository refreshTokens;
  private final BusinessCalendar calendar;
  private final TenancyApi tenancy;

  private final AuditApi audit;

  public UserService(
      UserRepository users,
      UserRoleRepository userRoles,
      RoleAssignmentService assignments,
      AccessService access,
      InvitationService invitations,
      PinService pins,
      TokenVersions tokenVersions,
      RefreshTokenRepository refreshTokens,
      BusinessCalendar calendar,
      TenancyApi tenancy,
      AuditApi audit) {
    this.users = users;
    this.userRoles = userRoles;
    this.assignments = assignments;
    this.access = access;
    this.invitations = invitations;
    this.pins = pins;
    this.tokenVersions = tokenVersions;
    this.refreshTokens = refreshTokens;
    this.calendar = calendar;
    this.tenancy = tenancy;
    this.audit = audit;
  }

  /** A person with the roles they hold. */
  public record Person(UserAccount account, List<HeldRole> roles) {}

  /**
   * One page of the people the asker may see.
   *
   * @throws DomainException {@code 403 AUTH-003} for a branch the asker doesn't manage users in
   */
  @Transactional(readOnly = true)
  public Page<Person> list(UUID by, UserFilter filter, PageParams params) {
    BranchScope scope = managed(by);
    if (filter.branchId() != null && !scope.includes(filter.branchId())) {
      throw new DomainException(IamError.PERMISSION_DENIED, Permission.USER_MANAGE.key());
    }
    var query = SORTING.query(params);
    Page<UserAccount> page = query.page(users.page(filter, scope, query));
    Map<UUID, List<HeldRole>> held =
        users.heldRoles(page.items().stream().map(UserAccount::id).toList());
    return page.map(account -> new Person(account, held.getOrDefault(account.id(), List.of())));
  }

  /**
   * One person.
   *
   * @throws DomainException {@code 404 REQ-001} for someone not of the shop, or not the asker's to
   *     see
   */
  @Transactional(readOnly = true)
  public Person get(UUID by, UUID id) {
    return visible(by, id);
  }

  /**
   * Adds a person with their roles. A person with an e-mail address is then invited ({@link
   * #invite}); one without signs in on registers with a PIN only.
   *
   * @throws InvalidRequestException {@code EMAIL_TAKEN} on {@code email}; the roles' field errors
   * @throws DomainException {@code 403 AUTH-003} for roles the asker may not give; {@code 403
   *     PLAN-001} over the plan's users (BIZ-06)
   */
  @Transactional
  public Person create(UUID by, String fullName, String email, List<RoleAssignment> roles) {
    tenancy.requireRoomFor(PlanLimit.USERS);
    String address = email == null || email.isBlank() ? null : email.strip();
    UUID id;
    try {
      id = users.create(fullName.strip(), address, by);
    } catch (DuplicateKeyException e) {
      throw new InvalidRequestException("email", InvalidField.EMAIL_TAKEN);
    }
    audit.record(
        AuditEntry.of("user.created", "app_user", id).after(Map.of("withEmail", address != null)));
    assignments.assign(by, id, roles);
    return person(id);
  }

  /**
   * E-mails a newly added person their invitation, after the transaction that added them: a failure
   * to send never undoes the person.
   *
   * @return whether one was sent
   */
  public boolean invite(UUID userId, Locale language) {
    UUID tenantId = RequestContext.current().map(RequestContext::tenantId).orElseThrow();
    return invitations.invite(tenantId, userId, language);
  }

  /**
   * Renames a person and sets their roles. A change of roles signs them out of their current tokens
   * (V9's trigger, AUTN-12).
   *
   * @throws DomainException {@code 404}, {@code 403 AUTH-003}, {@code 412 REQ-006}, or the role
   *     rules' {@code AUTH-003} and {@code 409 AUTH-012}
   */
  @Transactional
  public Person change(
      UUID by, UUID id, ExpectedVersion expected, String fullName, List<RoleAssignment> roles) {
    Person person = visible(by, id);
    String name = fullName.strip();
    if (!name.equals(person.account().fullName())) {
      mayManage(by, person);
    }
    expected.check(person.account().version());
    if (!users.rename(id, expected.version(), name, by)) {
      throw new DomainException(CommonError.CHANGED);
    }
    if (!name.equals(person.account().fullName())) {
      // The names themselves stay out of the log: who, not what they are called.
      audit.record(AuditEntry.of("user.renamed", "app_user", id));
    }
    assignments.assign(by, id, roles);
    return person(id);
  }

  /**
   * Turns a person off and signs them out everywhere: every token they hold stops working and every
   * refresh token is revoked. Turning off someone already off changes nothing.
   *
   * @throws DomainException {@code 404}, {@code 403 AUTH-003}, or {@code 409 AUTH-012} if nobody
   *     would be left to manage users in every branch
   */
  @Transactional
  public void deactivate(UUID by, UUID id) {
    Person person = visible(by, id);
    mayManage(by, person);
    int managersBefore = userRoles.everyBranchUserManagers();
    if (!users.deactivate(id, by)) {
      return;
    }
    if (managersBefore > 0 && userRoles.everyBranchUserManagers() == 0) {
      throw new DomainException(IamError.LAST_USER_MANAGER);
    }
    UUID tenantId = RequestContext.current().map(RequestContext::tenantId).orElseThrow();
    tokenVersions.raise(tenantId, id);
    refreshTokens.revokeAllOf(id, calendar.now());
    audit.record(AuditEntry.of("user.deactivated", "app_user", id));
    log.info("User {} turned off by {}: signed out everywhere", id, by);
  }

  /**
   * Sets or resets a person's staff PIN (AUTN-16). Registers get the new hash through sync.
   *
   * @throws DomainException {@code 404} or {@code 403 AUTH-003}
   * @throws InvalidRequestException {@code PIN_FORMAT} or {@code PIN_TOO_SIMPLE} on {@code pin}
   */
  @Transactional
  public void setPin(UUID by, UUID id, String pin) {
    mayManage(by, visible(by, id));
    pins.setPin(id, pin);
  }

  // ---- Who may see and change whom
  // ---------------------------------------------------------------

  private BranchScope managed(UUID by) {
    return access.branchScope(by, Permission.USER_MANAGE.key());
  }

  private Person person(UUID id) {
    UserAccount account =
        users.find(id).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    return new Person(account, users.heldRoles(List.of(id)).getOrDefault(id, List.of()));
  }

  /**
   * The person, if the asker may see them: they manage every branch, or one the person works in.
   */
  private Person visible(UUID by, UUID id) {
    Person person = person(id);
    BranchScope scope = managed(by);
    boolean sees =
        scope.allBranches()
            || person.roles().stream()
                .anyMatch(role -> role.branchId() != null && scope.includes(role.branchId()));
    if (!sees) {
      throw new DomainException(CommonError.NOT_FOUND);
    }
    return person;
  }

  /** The asker manages every branch the person works in, so the change is theirs to make. */
  private void mayManage(UUID by, Person person) {
    BranchScope scope = managed(by);
    boolean manages =
        scope.allBranches()
            || (!person.roles().isEmpty()
                && person.roles().stream()
                    .allMatch(role -> role.branchId() != null && scope.includes(role.branchId())));
    if (!manages) {
      throw new DomainException(IamError.PERMISSION_DENIED, Permission.USER_MANAGE.key());
    }
  }
}
