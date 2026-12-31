package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.audit.internal.model.AuditFilter;
import com.devcity.retailos.audit.internal.repository.AuditLogRepository;
import com.devcity.retailos.audit.internal.service.AuditSearchService;
import com.devcity.retailos.catalog.internal.model.Barcode;
import com.devcity.retailos.catalog.internal.model.ProductFilter;
import com.devcity.retailos.catalog.internal.repository.BarcodeRepository;
import com.devcity.retailos.catalog.internal.repository.BrandRepository;
import com.devcity.retailos.catalog.internal.repository.CategoryRepository;
import com.devcity.retailos.catalog.internal.repository.ProductRepository;
import com.devcity.retailos.catalog.internal.repository.ProductSearchRepository;
import com.devcity.retailos.catalog.internal.repository.SkuRepository;
import com.devcity.retailos.catalog.internal.repository.UnitConversionRepository;
import com.devcity.retailos.catalog.internal.repository.UnitRepository;
import com.devcity.retailos.catalog.internal.service.ProductService;
import com.devcity.retailos.devices.internal.model.Heartbeat;
import com.devcity.retailos.devices.internal.repository.DeviceRepository;
import com.devcity.retailos.devices.internal.repository.EnrollmentRepository;
import com.devcity.retailos.devices.internal.repository.HeartbeatRepository;
import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.RoleLimits;
import com.devcity.retailos.iam.internal.model.RoleAssignment;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.model.UserFilter;
import com.devcity.retailos.iam.internal.repository.AccountLinkRepository;
import com.devcity.retailos.iam.internal.repository.PinRepository;
import com.devcity.retailos.iam.internal.repository.RefreshTokenRepository;
import com.devcity.retailos.iam.internal.repository.RoleLimitRepository;
import com.devcity.retailos.iam.internal.repository.RoleRepository;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.iam.internal.repository.TokenVersionRepository;
import com.devcity.retailos.iam.internal.repository.TwoStepRepository;
import com.devcity.retailos.iam.internal.repository.UserRepository;
import com.devcity.retailos.iam.internal.repository.UserRoleRepository;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.iam.internal.service.UserService;
import com.devcity.retailos.inventory.internal.model.NewStockMovement;
import com.devcity.retailos.inventory.internal.repository.StockLedgerRepository;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import com.devcity.retailos.platform.paging.PageParams;
import com.devcity.retailos.tax.internal.repository.TaxRateRepository;
import com.devcity.retailos.tenancy.internal.repository.BranchRepository;
import com.devcity.retailos.tenancy.internal.repository.LogoRepository;
import com.devcity.retailos.tenancy.internal.repository.OnboardingRepository;
import com.devcity.retailos.tenancy.internal.repository.ReceiptSettingsRepository;
import com.devcity.retailos.tenancy.internal.repository.TenantRepository;
import com.devcity.retailos.testdata.TestShop;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.json.JsonMapper;

/**
 * TNT-06 (INV-01, ../Doc/security.html#tenant-isolation): every repository, and every REST endpoint
 * under {@code /api} and {@code /sync}, used by another shop finds nothing of this shop's, or is
 * refused. It grows with the application: the repositories and endpoints are read from the running
 * application, and one without a case here fails {@link #everyRepositoryHasACase} or {@link
 * #everyEndpointHasACase}. Tables are swept the same way, from the database, by {@code
 * RowLevelSecuritySmokeIT} (TEST-04), so a new table is covered without an entry here.
 *
 * <p>Adding a repository: a test below that sets this shop's data up and calls it as {@link
 * #grocer}, and its class in {@link #REPOSITORIES_WITH_A_CASE}. Adding an endpoint: a test that
 * calls it with the grocer's token for the pharmacy's data, expecting {@code 404}, {@code 403} or
 * nothing of the pharmacy's, and its {@code "METHOD /path"} in {@link #ENDPOINTS}, with the test's
 * name, or with why it holds no shop's data.
 *
 * <p>The application logs in as production's does: every connection of its pool switches to {@code
 * retailos_app} (DB-02), so row-level security applies to the endpoints as it would in production
 * (the owner login other tests use skips it). Flyway keeps the owner login, and this test writes
 * its set-up rows through {@link #owner}.
 */
class TenantIsolationIT extends WebIntegrationTest {

  /** The repositories with a case below. */
  static final Set<Class<?>> REPOSITORIES_WITH_A_CASE =
      Set.of(
          AccountLinkRepository.class,
          AuditLogRepository.class,
          BarcodeRepository.class,
          BranchRepository.class,
          BrandRepository.class,
          CategoryRepository.class,
          DeviceRepository.class,
          EnrollmentRepository.class,
          HeartbeatRepository.class,
          LogoRepository.class,
          OnboardingRepository.class,
          ProductRepository.class,
          ProductSearchRepository.class,
          PinRepository.class,
          ReceiptSettingsRepository.class,
          RefreshTokenRepository.class,
          RoleLimitRepository.class,
          RoleRepository.class,
          SignInRepository.class,
          SkuRepository.class,
          StockLedgerRepository.class,
          TaxRateRepository.class,
          TenantRepository.class,
          TokenVersionRepository.class,
          TwoStepRepository.class,
          UnitConversionRepository.class,
          UnitRepository.class,
          UserRepository.class,
          UserRoleRepository.class);

  /** Every endpoint under /api and /sync, and the test that covers it or why it needs none. */
  static final Map<String, String> ENDPOINTS =
      Map.ofEntries(
          Map.entry(
              "GET /api/v1/permissions",
              "the same for every shop: the permission catalog in code (PermissionsIT)"),
          Map.entry(
              "GET /api/v1/.well-known/jwks.json",
              "public: the signing keys' public halves, the same for every shop"),
          Map.entry(
              "GET /api/v1/role-limits",
              "test: anotherShopsTokenNeitherSeesNorChangesThisShopsRoleLimits"),
          Map.entry(
              "PUT /api/v1/role-limits/{roleId}",
              "test: anotherShopsTokenNeitherSeesNorChangesThisShopsRoleLimits (404)"),
          Map.entry("GET /api/v1/audit", "test: anotherShopsAuditorSeesNoneOfThisShopsEntries"),
          Map.entry(
              "GET /api/v1/categories",
              "test: anotherShopsTokenReachesNoneOfThisShopsCategoriesOrBrands"),
          Map.entry(
              "POST /api/v1/categories",
              "test: anotherShopsTokenReachesNoneOfThisShopsCategoriesOrBrands (this shop's"
                  + " parent is invalid)"),
          Map.entry(
              "PUT /api/v1/categories/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsCategoriesOrBrands (404)"),
          Map.entry(
              "PUT /api/v1/categories/order",
              "test: anotherShopsTokenReachesNoneOfThisShopsCategoriesOrBrands (not its own)"),
          Map.entry(
              "GET /api/v1/units", "test: anotherShopsTokenReachesNoneOfThisShopsUnitsOrPacks"),
          Map.entry(
              "GET /api/v1/products", "test: anotherShopsTokenReachesNoneOfThisShopsProducts"),
          Map.entry(
              "POST /api/v1/products",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (this shop's category,"
                  + " tax rate and unit are invalid)"),
          Map.entry(
              "GET /api/v1/products/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (404)"),
          Map.entry(
              "PUT /api/v1/products/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (404)"),
          Map.entry(
              "POST /api/v1/products/{id}/archive",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (404)"),
          Map.entry(
              "POST /api/v1/products/{id}/restore",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (404)"),
          Map.entry(
              "POST /api/v1/products/{id}/image",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (404)"),
          Map.entry(
              "DELETE /api/v1/products/{id}/image",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (404)"),
          Map.entry(
              "GET /api/v1/tax-rates", "test: anotherShopsTokenReachesNoneOfThisShopsProducts"),
          Map.entry(
              "POST /api/v1/products/{id}/skus",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (404)"),
          Map.entry(
              "PUT /api/v1/skus/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsProducts (404)"),
          Map.entry(
              "POST /api/v1/skus/{id}/barcodes",
              "test: anotherShopsTokenReachesNoneOfThisShopsBarcodes (404)"),
          Map.entry(
              "DELETE /api/v1/skus/{id}/barcodes/{code}",
              "test: anotherShopsTokenReachesNoneOfThisShopsBarcodes (404)"),
          Map.entry(
              "GET /api/v1/barcodes/{code}",
              "test: anotherShopsTokenReachesNoneOfThisShopsBarcodes (404)"),
          Map.entry(
              "POST /api/v1/barcodes/read",
              "test: anotherShopsTokenReachesNoneOfThisShopsBarcodes (read, nothing found)"),
          Map.entry(
              "POST /api/v1/units",
              "test: anotherShopsTokenReachesNoneOfThisShopsUnitsOrPacks (made in its own shop)"),
          Map.entry(
              "PUT /api/v1/units/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsUnitsOrPacks (404)"),
          Map.entry(
              "GET /api/v1/skus/{id}/unit-conversions",
              "test: anotherShopsTokenReachesNoneOfThisShopsUnitsOrPacks (404)"),
          Map.entry(
              "PUT /api/v1/skus/{id}/unit-conversions",
              "test: anotherShopsTokenReachesNoneOfThisShopsUnitsOrPacks (404)"),
          Map.entry(
              "GET /api/v1/brands",
              "test: anotherShopsTokenReachesNoneOfThisShopsCategoriesOrBrands"),
          Map.entry(
              "POST /api/v1/brands",
              "test: anotherShopsTokenReachesNoneOfThisShopsCategoriesOrBrands (made in its own"
                  + " shop)"),
          Map.entry(
              "PUT /api/v1/brands/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsCategoriesOrBrands (404)"),
          Map.entry(
              "GET /api/v1/branches", "test: anotherShopsTokenReachesNoneOfThisShopsBranches"),
          Map.entry(
              "POST /api/v1/branches",
              "test: anotherShopsTokenReachesNoneOfThisShopsBranches (made in its own shop)"),
          Map.entry(
              "PUT /api/v1/branches/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsBranches (404)"),
          Map.entry(
              "GET /api/v1/branches/{id}/registers",
              "test: anotherShopsTokenReachesNoneOfThisShopsBranches (404)"),
          Map.entry(
              "POST /api/v1/branches/{id}/registers",
              "test: anotherShopsTokenReachesNoneOfThisShopsBranches (404)"),
          Map.entry(
              "POST /api/v1/devices/{id}/token",
              "public: the assertion's shop is set, and the device and its key are found only"
                  + " there (DeviceTokenIT, aBadReusedOrForeignAssertionGetsNoToken)"),
          Map.entry("GET /api/v1/devices", "test: anotherShopsTokenListsNoneOfThisShopsDevices"),
          Map.entry(
              "GET /api/v1/devices/{id}",
              "test: anotherShopsTokenListsNoneOfThisShopsDevices (404)"),
          Map.entry(
              "POST /api/v1/devices/{id}/lock",
              "test: anotherShopsTokenCantLockOrUnlockThisShopsDevice (404)"),
          Map.entry(
              "POST /api/v1/devices/{id}/unlock",
              "test: anotherShopsTokenCantLockOrUnlockThisShopsDevice (404)"),
          Map.entry(
              "POST /sync/v1/heartbeat",
              "device: the register's own token sets the shop and its X-Device-Id the device"
                  + " (heartbeatsAnotherShopNeitherAddsToNorDeletesThisShops)"),
          Map.entry(
              "POST /api/v1/devices/enroll",
              "public: the code's hash leads to its own shop only, where the rest runs (EnrollIT)"),
          Map.entry(
              "POST /api/v1/registers/{id}/enrollment-codes",
              "test: anotherShopsTokenCantMakeACodeForThisShopsRegister (404)"),
          Map.entry(
              "PUT /api/v1/registers/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsBranches (404)"),
          Map.entry(
              "GET /api/v1/roles", "test: anotherShopsTokenNeitherSeesNorChangesThisShopsRoles"),
          Map.entry(
              "POST /api/v1/roles",
              "test: anotherShopsTokenNeitherSeesNorChangesThisShopsRoles (made in its own shop)"),
          Map.entry(
              "PUT /api/v1/roles/{id}",
              "test: anotherShopsTokenNeitherSeesNorChangesThisShopsRoles (404)"),
          Map.entry("GET /api/v1/users", "test: anotherShopsTokenReachesNoneOfThisShopsPeople"),
          Map.entry(
              "POST /api/v1/users",
              "test: anotherShopsTokenReachesNoneOfThisShopsPeople (this shop's role is invalid)"),
          Map.entry(
              "GET /api/v1/users/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsPeople (404)"),
          Map.entry(
              "PUT /api/v1/users/{id}",
              "test: anotherShopsTokenReachesNoneOfThisShopsPeople (404)"),
          Map.entry(
              "POST /api/v1/users/{id}/deactivate",
              "test: anotherShopsTokenReachesNoneOfThisShopsPeople (404)"),
          Map.entry(
              "PUT /api/v1/users/{id}/pin",
              "test: anotherShopsTokenReachesNoneOfThisShopsPeople (404)"),
          Map.entry(
              "GET /api/v1/test-isolation/brands",
              "test: anotherShopsTokenListsNoneOfThisShopsBrands"),
          Map.entry(
              "GET /api/v1/auth/pin/staff",
              "device: the register's token sets the shop and branch; another branch's people"
                  + " aren't listed (PinSignInIT.theRegisterListsWhoCanSignInHereWithAPin)"),
          Map.entry(
              "POST /api/v1/auth/pin",
              "device: the register's token sets the shop; another shop's person is AUTH-010"
                  + " (PinSignInIT.someoneFromAnotherBranchOrShopCantSignInHere)"),
          Map.entry(
              "POST /api/v1/auth/invitations/accept",
              "public: the link's token is found only in its own shop (InvitationIT)"),
          Map.entry(
              "GET /api/v1/tenant", "test: anotherShopsTokenReadsAndChangesOnlyItsOwnProfile"),
          Map.entry("GET /api/v1/tenant/plan", "test: anotherShopCountsOnlyItsOwnPlanUsage"),
          Map.entry(
              "PUT /api/v1/tenant/modules/{key}",
              "test: anotherShopsTokenSwitchesOnlyItsOwnModules"),
          Map.entry(
              "GET /api/v1/onboarding",
              "test: anotherShopsTokenSeesAndRecordsOnlyItsOwnOnboarding"),
          Map.entry(
              "PUT /api/v1/onboarding/{step}",
              "test: anotherShopsTokenSeesAndRecordsOnlyItsOwnOnboarding"),
          Map.entry(
              "GET /api/v1/tenant/settings",
              "test: anotherShopsTokenGetsNeitherThisShopsReceiptSettingsNorItsLogo"),
          Map.entry(
              "PUT /api/v1/tenant/settings",
              "test: anotherShopsTokenGetsNeitherThisShopsReceiptSettingsNorItsLogo"),
          Map.entry(
              "GET /api/v1/tenant/logo",
              "test: anotherShopsTokenGetsNeitherThisShopsReceiptSettingsNorItsLogo"),
          Map.entry(
              "POST /api/v1/tenant/logo",
              "own shop: stores the token's shop's logo only, as the repository case shows"),
          Map.entry(
              "PUT /api/v1/tenant", "test: anotherShopsTokenReadsAndChangesOnlyItsOwnProfile"),
          Map.entry(
              "POST /api/v1/signup",
              "public: makes a new shop, as that shop, and reads no other (SignUpIT)"),
          Map.entry(
              "POST /api/v1/signup/verify",
              "public: the link's token is found only in its own shop (SignUpIT)"),
          Map.entry(
              "POST /api/v1/auth/login",
              "public: answers with a shop's data only to its account's password (SignInIT)"),
          Map.entry(
              "POST /api/v1/auth/logout",
              "own sign-in: revokes only the caller's own token family, in the caller's shop"),
          Map.entry(
              "POST /api/v1/auth/mfa/confirm",
              "own account: the token's user in the token's shop, as setup"),
          Map.entry(
              "POST /api/v1/auth/mfa/setup", "own account: the token's user in the token's shop"),
          Map.entry("GET /api/v1/me", "meAnotherShopsTokenSeesNothingOfThisShopsPerson"),
          Map.entry(
              "PUT /api/v1/me/password",
              "own account: the token's user in the token's shop (MyAccountIT)"),
          Map.entry(
              "PUT /api/v1/me/language",
              "own account: the token's user in the token's shop (MyAccountIT)"),
          Map.entry(
              "GET /api/v1/me/sessions",
              "refreshTokensAnotherShopCanNeitherFindNorRevokeThisShops"),
          Map.entry(
              "DELETE /api/v1/me/sessions/{id}",
              "refreshTokensAnotherShopCanNeitherFindNorRevokeThisShops"),
          Map.entry(
              "POST /api/v1/auth/password-reset",
              "public: always 202; the link goes only to the e-mail's own account"
                  + " (PasswordResetIT)"),
          Map.entry(
              "POST /api/v1/auth/password-reset/confirm",
              "public: the link's token is found only in its own shop"
                  + " (accountLinksAnotherShop...)"),
          Map.entry(
              "POST /api/v1/auth/refresh",
              "public: the cookie's token is found only in its own shop"
                  + " (refreshTokensAnotherShop...)"));

  /** A stand-in for a list endpoint, until the catalog's own arrive (CAT tasks). */
  @TestConfiguration
  static class Probe {

    @RestController
    static class Brands {

      private final BrandRepository brands;

      Brands(BrandRepository brands) {
        this.brands = brands;
      }

      // Read-only and in a transaction, as a service is: outside one no shop is set, and a query
      // sees nothing at all (TenantTransactionManager, TNT-02).
      @GetMapping("/api/v1/test-isolation/brands")
      @Transactional(readOnly = true)
      public List<String> names() {
        return brands.findByArchivedAtIsNullOrderByName().stream()
            .map(brand -> brand.getName())
            .toList();
      }
    }
  }

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired ApplicationContext context;
  @Autowired AccessTokens tokens;
  @Autowired BrandRepository brands;
  @Autowired StockLedgerRepository ledger;
  @Autowired TenantRepository tenants;
  @Autowired UserRoleRepository userRoles;
  @Autowired SignInRepository signIns;
  @Autowired TwoStepRepository twoSteps;
  @Autowired RefreshTokenRepository refreshTokens;
  @Autowired TokenVersionRepository tokenVersions;
  @Autowired AccountLinkRepository accountLinks;
  @Autowired PinRepository pins;
  @Autowired EnrollmentRepository enrollments;
  @Autowired DeviceRepository deviceRepository;
  @Autowired HeartbeatRepository heartbeats;
  @Autowired BranchRepository branchRepository;
  @Autowired CategoryRepository categories;
  @Autowired UnitRepository unitRepository;
  @Autowired ProductRepository productRepository;
  @Autowired ProductSearchRepository productSearch;
  @Autowired SkuRepository skuRepository;
  @Autowired BarcodeRepository barcodeRepository;
  @Autowired TaxRateRepository taxRates;
  @Autowired UnitConversionRepository unitConversions;
  @Autowired AuditLogRepository auditLog;
  @Autowired RoleRepository roles;
  @Autowired UserRepository users;
  @Autowired RoleLimitRepository roleLimits;
  @Autowired ReceiptSettingsRepository receiptSettings;
  @Autowired LogoRepository logos;
  @Autowired OnboardingRepository onboarding;

  TestShop pharmacy;
  UUID pharmacyBatch;
  UUID pharmacyManager;
  UUID grocer;

  @BeforeEach
  void twoShops() {
    pharmacy = TestShop.create(owner, "City Pharmacy & Mart", "CMB01");
    pharmacyBatch =
        pharmacy.batch(pharmacy.product("Paracetamol 500mg").create()).lot("B-1001").create();
    pharmacyManager = pharmacy.user("Nimal Perera");
    pharmacy.grant(pharmacyManager, pharmacy.role("Manager", "sale.discount.override"), null);
    owner
        .sql("insert into brand (tenant_id, name) values (:t, 'Panadol')")
        .param("t", pharmacy.tenant())
        .update();
    owner
        .sql(
            "insert into tenant_module (tenant_id, module_key, enabled)"
                + " values (:t, 'PHARMACY', true)")
        .param("t", pharmacy.tenant())
        .update();
    grocer =
        owner
            .sql("insert into tenant (name) values ('Hill Grocers') returning id")
            .query(UUID.class)
            .single();
  }

  // ---- The registers -------------------------------------------------------------------------

  @Test
  void everyRepositoryHasACase() {
    Set<String> found = new TreeSet<>();
    context
        .getBeansWithAnnotation(Repository.class)
        .values()
        .forEach(bean -> found.add(name(bean)));
    context
        .getBeansOfType(org.springframework.data.repository.Repository.class)
        .values()
        .forEach(bean -> found.add(name(bean)));
    found.removeIf(name -> !name.startsWith("com.devcity.retailos."));

    assertThat(found)
        .as("repositories, each needing a cross-shop case in TenantIsolationIT")
        .isEqualTo(
            REPOSITORIES_WITH_A_CASE.stream()
                .map(Class::getName)
                .collect(Collectors.toCollection(TreeSet::new)));
  }

  @Test
  void everyEndpointHasACase() {
    Set<String> found = new TreeSet<>();
    context
        .getBeansOfType(RequestMappingHandlerMapping.class)
        .values()
        .forEach(mapping -> mapping.getHandlerMethods().keySet().forEach(info -> add(info, found)));
    found.removeIf(endpoint -> !endpoint.contains(" /api/") && !endpoint.contains(" /sync/"));

    assertThat(found)
        .as("endpoints, each needing a cross-shop case in TenantIsolationIT")
        .isEqualTo(new TreeSet<>(ENDPOINTS.keySet()));
  }

  /** The repository's own class or interface, behind Spring's proxies. */
  static String name(Object bean) {
    if (Proxy.isProxyClass(bean.getClass())) {
      return Arrays.stream(ClassUtils.getAllInterfaces(bean))
          .map(Class::getName)
          .filter(name -> name.startsWith("com.devcity.retailos."))
          .findFirst()
          .orElse(bean.getClass().getName());
    }
    return ClassUtils.getUserClass(bean).getName();
  }

  static void add(RequestMappingInfo info, Set<String> found) {
    Set<String> methods =
        info.getMethodsCondition().getMethods().isEmpty()
            ? Set.of("ANY")
            : info.getMethodsCondition().getMethods().stream()
                .map(Enum::name)
                .collect(Collectors.toSet());
    for (String method : methods) {
      for (String path : info.getPatternValues()) {
        found.add(method + " " + path);
      }
    }
  }

  // ---- Repositories, as another shop ---------------------------------------------------------

  @Test
  void brandsAnotherShopFindsNoneOfThisShops() {
    List<String> seen =
        asApp(
            grocer,
            db ->
                brands.findAll().stream()
                    .map(brand -> brand.getName())
                    .filter("Panadol"::equals)
                    .toList());

    assertThat(seen).isEmpty();
  }

  @Test
  void categoriesAnotherShopFindsNoneOfThisShops() {
    UUID medicine = pharmacy.category();

    boolean seen = asApp(grocer, db -> categories.findById(medicine).isPresent());
    boolean children = asApp(grocer, db -> categories.existsByParentId(medicine));

    assertThat(seen).isFalse();
    int listed = asApp(grocer, db -> categories.findAllByOrderBySortOrderAscNameAsc().size());
    assertThat(listed).isZero();
    assertThat(children).isFalse();
  }

  @Test
  void unitsAndPacksAnotherShopFindsNoneOfThisShops() {
    UUID strip = pharmacy.unit();
    UUID sku = pharmacySku();

    boolean unitSeen = asApp(grocer, db -> unitRepository.findById(strip).isPresent());
    boolean inUse = asApp(grocer, db -> unitRepository.inUse().contains(strip));
    boolean skuSeen = asApp(grocer, db -> unitConversions.sku(sku).isPresent());
    boolean touched = asApp(grocer, db -> unitConversions.touchSku(sku, 0, null));
    int packs = asApp(grocer, db -> unitConversions.conversions(sku).size());

    assertThat(unitSeen).isFalse();
    assertThat(inUse).isFalse();
    assertThat(skuSeen).isFalse();
    assertThat(touched).isFalse();
    assertThat(packs).isZero();
    assertThatThrownBy(() ->
            asApp(
                grocer,
                db -> {
                  unitConversions.replace(
                      sku,
                      List.of(
                          new com.devcity.retailos.catalog.internal.model.PackSize(
                              strip, java.math.BigDecimal.TEN)),
                      null);
                  return null;
                }))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void productsSkusAndTaxRatesAnotherShopFindsNoneOfThisShops() {
    UUID product = pharmacyProduct();
    UUID sku = pharmacySku();
    UUID vat = pharmacy.taxRate();

    boolean productSeen = asApp(grocer, db -> productRepository.findById(product).isPresent());
    boolean skuSeen = asApp(grocer, db -> skuRepository.findById(sku).isPresent());
    String code =
        owner
            .sql("select sku_code from sku where id = :id")
            .param("id", sku)
            .query(String.class)
            .single();
    boolean codeTaken = asApp(grocer, db -> skuRepository.existsBySkuCodeIgnoreCase(code));
    boolean codeTakenHere =
        asApp(pharmacy.tenant(), db -> skuRepository.existsBySkuCodeIgnoreCase(code));
    int found =
        asApp(
            grocer,
            db ->
                productSearch
                    .page(
                        new ProductFilter(null, null, null, false),
                        ProductService.SORTING.query(
                            new com.devcity.retailos.platform.paging.PageParams(null, null, null)))
                    .size());
    boolean rateSeen = asApp(grocer, db -> taxRates.find(vat).isPresent());
    int rates = asApp(grocer, db -> taxRates.all().size());

    assertThat(productSeen).isFalse();
    assertThat(skuSeen).isFalse();
    assertThat(codeTaken).isFalse();
    assertThat(codeTakenHere).isTrue();
    assertThat(found).isZero();
    assertThat(rateSeen).isFalse();
    assertThat(rates).isZero();
  }

  UUID pharmacyProduct() {
    return owner
        .sql("select id from product where tenant_id = :t limit 1")
        .param("t", pharmacy.tenant())
        .query(UUID.class)
        .single();
  }

  @Test
  void anotherShopsTokenReachesNoneOfThisShopsProducts() throws Exception {
    UUID product = pharmacyProduct();
    String path = "/api/v1/products/" + product;
    String grocerEditor = tokenWith(grocer, "catalog.edit");
    String change =
        "{\"name\":\"Taken\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":false}"
            .formatted(pharmacy.category(), pharmacy.taxRate());

    HttpResponse<String> listed = send("GET", "/api/v1/products", grocerEditor, null, null);
    HttpResponse<String> read = send("GET", path, grocerEditor, null, null);
    HttpResponse<String> changed = send("PUT", path, grocerEditor, change, "\"0\"");
    HttpResponse<String> archived = send("POST", path + "/archive", grocerEditor, null, null);
    HttpResponse<String> restored = send("POST", path + "/restore", grocerEditor, null, null);
    // CATL-08: the image is the product's, and refused before the file is looked at.
    HttpResponse<String> imaged = uploadFile(path + "/image", grocerEditor, new byte[] {1, 2, 3});
    HttpResponse<String> unimaged = send("DELETE", path + "/image", grocerEditor, null, null);
    HttpResponse<String> made =
        send(
            "POST",
            "/api/v1/products",
            grocerEditor,
            ("{\"name\":\"Mine\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":false,"
                    + "\"sku\":{\"skuCode\":\"MINE-1\",\"baseUnitId\":\"%s\"}}")
                .formatted(pharmacy.category(), pharmacy.taxRate(), pharmacy.unit()),
            null);
    HttpResponse<String> rates = send("GET", "/api/v1/tax-rates", grocerEditor, null, null);
    HttpResponse<String> skuAdded =
        send(
            "POST",
            path + "/skus",
            grocerEditor,
            "{\"skuCode\":\"MINE-2\",\"baseUnitId\":\"%s\"}".formatted(pharmacy.unit()),
            null);
    HttpResponse<String> skuChanged =
        send(
            "PUT",
            "/api/v1/skus/" + pharmacySku(),
            grocerEditor,
            "{\"skuCode\":\"TAKEN\",\"soldByWeight\":false,\"archived\":true}",
            "\"0\"");

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(listed.body()).doesNotContain(product.toString());
    assertThat(read.statusCode()).isEqualTo(404);
    assertThat(changed.statusCode()).isEqualTo(404);
    assertThat(archived.statusCode()).isEqualTo(404);
    assertThat(restored.statusCode()).isEqualTo(404);
    assertThat(imaged.statusCode()).as(imaged.body()).isEqualTo(404);
    assertThat(unimaged.statusCode()).isEqualTo(404);
    assertThat(made.statusCode()).as(made.body()).isEqualTo(400);
    assertThat(made.body()).contains("categoryId", "taxRateId", "sku.baseUnitId");
    assertThat(skuAdded.statusCode()).isEqualTo(404);
    assertThat(skuChanged.statusCode()).isEqualTo(404);
    assertThat(rates.statusCode()).isEqualTo(200);
    assertThat(rates.body()).doesNotContain(pharmacy.taxRate().toString());
  }

  /**
   * CATL-05: another shop neither finds, adds to nor removes this shop's barcodes, and may stock
   * the same EAN-13 itself: codes are unique per shop (INV-01). CATL-06: its scans of this shop's
   * codes, a 2D code's GTIN or a scale label's PLU, find nothing.
   */
  @Test
  void anotherShopsTokenReachesNoneOfThisShopsBarcodes() throws Exception {
    UUID sku = pharmacySku();
    owner
        .sql(
            "insert into barcode (tenant_id, sku_id, code, type)"
                + " values (:t, :s, '4791234567891', 'EAN13')")
        .param("t", pharmacy.tenant())
        .param("s", sku)
        .update();
    owner
        .sql(
            "insert into barcode (tenant_id, sku_id, code, type)"
                + " values (:t, :s, '01234', 'PLU')")
        .param("t", pharmacy.tenant())
        .param("s", sku)
        .update();
    String grocerEditor = tokenWith(grocer, "catalog.edit");
    List<String> scans = new ArrayList<>();
    for (String data :
        new String[] {"4791234567891", "(01)04791234567891(10)A1", "2001234012508"}) {
      HttpResponse<String> read =
          send("POST", "/api/v1/barcodes/read", grocerEditor, "{\"data\":\"" + data + "\"}", null);
      scans.add(read.statusCode() + " " + JSON.readTree(read.body()).get("match"));
    }
    int plus =
        asApp(
            grocer,
            db -> barcodeRepository.findByTypeAndCodeIn(Barcode.Type.PLU, List.of("01234")).size());

    HttpResponse<String> found =
        send("GET", "/api/v1/barcodes/4791234567891", grocerEditor, null, null);
    HttpResponse<String> added =
        send(
            "POST",
            "/api/v1/skus/" + sku + "/barcodes",
            grocerEditor,
            "{\"code\":\"4791234567884\",\"type\":\"EAN13\"}",
            null);
    HttpResponse<String> removed =
        send("DELETE", "/api/v1/skus/" + sku + "/barcodes/4791234567891", grocerEditor, null, null);
    int seen = asApp(grocer, db -> barcodeRepository.findByCodeIn(List.of("4791234567891")).size());
    int ofTheSku =
        asApp(grocer, db -> barcodeRepository.findBySkuIdInOrderByCode(List.of(sku)).size());
    boolean onPack =
        asApp(grocer, db -> barcodeRepository.existsBySkuIdAndUnitId(sku, pharmacy.unit()));
    int seenHere =
        asApp(
            pharmacy.tenant(),
            db -> barcodeRepository.findByCodeIn(List.of("4791234567891")).size());

    assertThat(found.statusCode()).isEqualTo(404);
    assertThat(added.statusCode()).isEqualTo(404);
    assertThat(removed.statusCode()).isEqualTo(404);
    assertThat(scans).containsOnly("200 null");
    assertThat(plus).isZero();
    assertThat(seen).isZero();
    assertThat(ofTheSku).isZero();
    assertThat(onPack).isFalse();
    assertThat(seenHere).isOne();
    int left =
        owner
            .sql("select count(*) from barcode where tenant_id = :t")
            .param("t", pharmacy.tenant())
            .query(Integer.class)
            .single();
    assertThat(left).isEqualTo(2);
  }

  /** A multipart upload of one file in the field {@code file}, as the admin app sends it. */
  HttpResponse<String> uploadFile(String path, String token, byte[] content) throws Exception {
    String boundary = "----retailos" + UUID.randomUUID();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"file\""
                + "\r\nContent-Type: application/octet-stream\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(content);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  /** The SKU of the pharmacy's product, kept in the shop's unit Strip. */
  UUID pharmacySku() {
    return owner
        .sql("select id from sku where tenant_id = :t limit 1")
        .param("t", pharmacy.tenant())
        .query(UUID.class)
        .single();
  }

  @Test
  void stockAnotherShopCanNeitherSeeNorMoveThisShopsBatch() {
    Quantity onHand =
        asApp(
            pharmacy.tenant(),
            db -> {
              ledger.append(receipt(pharmacyBatch, pharmacyManager));
              return ledger.onHand(pharmacyBatch);
            });
    assertThat(onHand).isEqualTo(Quantity.of("10"));

    Quantity seenByTheGrocer = asApp(grocer, db -> ledger.onHand(pharmacyBatch));
    assertThat(seenByTheGrocer).isEqualTo(Quantity.of("0"));
    assertThatThrownBy(() ->
            asApp(
                grocer,
                db -> {
                  ledger.append(receipt(pharmacyBatch, pharmacyManager));
                  return null;
                }))
        .isInstanceOf(EmptyResultDataAccessException.class);
  }

  @Test
  void branchesAnotherShopNeitherSeesNorChangesThisShops() {
    UUID branch = pharmacy.branch();
    UUID register = pharmacy.register();

    List<UUID> listed =
        asApp(grocer, db -> branchRepository.branches().stream().map(b -> b.id()).toList());
    boolean found = asApp(grocer, db -> branchRepository.branch(branch).isPresent());
    int registers = asApp(grocer, db -> branchRepository.registers(branch).size());
    boolean registerFound = asApp(grocer, db -> branchRepository.register(register).isPresent());
    boolean changed =
        asApp(grocer, db -> branchRepository.changeBranch(branch, 0, "Taken", null, null, null));
    boolean registerChanged =
        asApp(grocer, db -> branchRepository.changeRegister(register, 0, "Taken", false, null));

    assertThat(listed).doesNotContain(branch);
    assertThat(found).isFalse();
    assertThat(registers).isZero();
    assertThat(registerFound).isFalse();
    assertThat(changed).isFalse();
    assertThat(registerChanged).isFalse();
  }

  @Test
  void tenantAnotherShopSeesOnlyItsOwnStatusAndModules() {
    List<String> modules = asApp(grocer, db -> tenants.enabledModules());

    assertThat(modules).doesNotContain("PHARMACY");
    Optional<String> status = asApp(grocer, db -> tenants.status());
    assertThat(status).hasValue("TRIAL");
    boolean foreignBranch = asApp(grocer, db -> tenants.branchOpen(pharmacy.branch()));
    boolean ownBranch = asApp(pharmacy.tenant(), db -> tenants.branchOpen(pharmacy.branch()));
    assertThat(foreignBranch).isFalse();
    assertThat(ownBranch).isTrue();
  }

  @Test
  void signInAnotherShopReadsNoneOfThisShopsPeople() {
    Optional<SignedInProfile> seen = asApp(grocer, db -> signIns.profile(pharmacyManager));

    // The account lookup by e-mail reads every shop on purpose (V7); the rest is per shop.
    assertThat(seen).isEmpty();
  }

  @Test
  void signInAnotherShopCantConfirmThisShopsOwnersEmail() {
    owner
        .sql("update app_user set email_unverified = true where id = :id")
        .param("id", pharmacyManager)
        .update();

    boolean seenByTheGrocer = asApp(grocer, db -> signIns.emailUnverified(pharmacyManager));
    boolean confirmedByTheGrocer = asApp(grocer, db -> signIns.confirmEmail(pharmacyManager));
    boolean seenByItsShop =
        asApp(pharmacy.tenant(), db -> signIns.emailUnverified(pharmacyManager));
    boolean confirmedByItsShop =
        asApp(pharmacy.tenant(), db -> signIns.confirmEmail(pharmacyManager));

    assertThat(seenByTheGrocer).isFalse();
    assertThat(confirmedByTheGrocer).isFalse();
    assertThat(seenByItsShop).isTrue();
    assertThat(confirmedByItsShop).isTrue();
  }

  @Test
  void twoStepAnotherShopFindsNoneOfThisShopsPeople() {
    Optional<?> state = asApp(grocer, db -> twoSteps.state(pharmacyManager));
    boolean started = asApp(grocer, db -> twoSteps.startSetup(pharmacyManager, new byte[] {1}));

    assertThat(state).isEmpty();
    assertThat(started).isFalse();
  }

  @Test
  void twoStepAnotherShopsTokenCantTouchThisShopsPerson() throws Exception {
    // A token from the grocer naming the pharmacy's manager: the grocer has no such person, so it
    // is refused (AUTN-12), and nothing of the pharmacy's is touched either way.
    String token =
        tokens
            .issue(new AccessTokens.Subject(pharmacyManager, grocer, null, null, List.of(), 0))
            .value();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/mfa/setup"))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .POST(HttpRequest.BodyPublishers.noBody())
            .build();
    HttpResponse<String> response;
    try (HttpClient client = HttpClient.newHttpClient()) {
      response = client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(
            owner
                .sql("select mfa_secret is null from app_user where id = :id")
                .param("id", pharmacyManager)
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @Test
  void meAnotherShopsTokenSeesNothingOfThisShopsPerson() throws Exception {
    // A token from the grocer naming the pharmacy's manager: the grocer has no such person, so it
    // is refused, and nothing of the pharmacy's person comes back (ADMA-01).
    String token =
        tokens
            .issue(new AccessTokens.Subject(pharmacyManager, grocer, null, null, List.of(), 0))
            .value();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me"))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .GET()
            .build();
    HttpResponse<String> response;
    try (HttpClient client = HttpClient.newHttpClient()) {
      response = client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.body()).doesNotContain(pharmacyManager.toString());
  }

  @Test
  void refreshTokensAnotherShopCanNeitherFindNorRevokeThisShops() {
    UUID family = UUID.randomUUID();
    asApp(
        pharmacy.tenant(),
        db -> {
          refreshTokens.add(
              pharmacyManager,
              family,
              "pharmacy-token-hash",
              Instant.parse("2030-01-01T00:00:00Z"));
          // asApp rolls back: write it as the owner too, so the grocer's look has a row to miss.
          return null;
        });
    owner
        .sql(
            "insert into refresh_token (tenant_id, user_id, family_id, token_hash, expires_at)"
                + " values (:t, :u, :f, 'pharmacy-token-hash', now() + interval '1 day')")
        .param("t", pharmacy.tenant())
        .param("u", pharmacyManager)
        .param("f", family)
        .update();

    Optional<?> found = asApp(grocer, db -> refreshTokens.find("pharmacy-token-hash"));
    int revoked =
        asApp(
            grocer,
            db -> refreshTokens.revokeFamily(family, Instant.parse("2026-12-15T00:00:00Z")));
    // ADMA-11: the person's sign-ins, as their own account lists and ends them.
    List<?> sessions = asApp(grocer, db -> refreshTokens.sessions(pharmacyManager, Instant.now()));
    int ended =
        asApp(
            grocer,
            db ->
                refreshTokens.revokeFamilyOf(
                    pharmacyManager, family, Instant.parse("2026-12-15T00:00:00Z")));
    int others =
        asApp(
            grocer,
            db ->
                refreshTokens.revokeAllOfBut(
                    pharmacyManager, UUID.randomUUID(), Instant.parse("2026-12-15T00:00:00Z")));

    assertThat(found).isEmpty();
    assertThat(revoked).isZero();
    assertThat(sessions).isEmpty();
    assertThat(ended).isZero();
    assertThat(others).isZero();
  }

  @Test
  void tokenVersionsAnotherShopCanNeitherReadNorRaiseThisShops() {
    int before = version(pharmacyManager);

    Optional<Integer> seen = asApp(grocer, db -> tokenVersions.current(pharmacyManager));
    // asApp rolls back; the raise must change nothing even inside its transaction.
    int during =
        asApp(
            grocer,
            db -> {
              tokenVersions.raise(pharmacyManager);
              return db.sql("select count(*) from app_user where id = :id and token_version <> :v")
                  .param("id", pharmacyManager)
                  .param("v", before)
                  .query(Integer.class)
                  .single();
            });

    assertThat(seen).isEmpty();
    assertThat(during).isZero();
  }

  int version(UUID user) {
    return owner
        .sql("select token_version from app_user where id = :id")
        .param("id", user)
        .query(Integer.class)
        .single();
  }

  @Test
  void accountLinksAnotherShopCanNeitherFindNorUseThisShops() {
    owner
        .sql(
            "insert into account_link (tenant_id, user_id, purpose, token_hash, expires_at) values"
                + " (:t, :u, 'PASSWORD_RESET', 'pharmacy-link-hash', now() + interval '1 hour')")
        .param("t", pharmacy.tenant())
        .param("u", pharmacyManager)
        .update();

    Optional<?> found =
        asApp(
            grocer,
            db ->
                accountLinks.find(
                    "pharmacy-link-hash", AccountLinkRepository.Purpose.PASSWORD_RESET));
    boolean made =
        asApp(
            grocer,
            db ->
                accountLinks.madeSince(
                    pharmacyManager,
                    AccountLinkRepository.Purpose.PASSWORD_RESET,
                    Instant.parse("2020-01-01T00:00:00Z")));

    assertThat(found).isEmpty();
    assertThat(made).isFalse();
  }

  @Test
  void pinsAnotherShopCanNeitherReadNorSetThisShops() {
    owner
        .sql("update app_user set pin_hash = '$argon2id$v=19$m=65536,t=3,p=1$x$y' where id = :id")
        .param("id", pharmacyManager)
        .update();

    Optional<String> hash = asApp(grocer, db -> pins.pinHash(pharmacyManager));
    boolean set = asApp(grocer, db -> pins.replacePinHash(pharmacyManager, "changed"));

    assertThat(hash).isEmpty();
    assertThat(set).isFalse();
  }

  @Test
  void auditLogAnotherShopReadsNoneOfThisShopsEntriesAndWritesToItsOwn() {
    owner
        .sql(
            "insert into audit_log (tenant_id, occurred_at, action, entity)"
                + " values (:t, now(), 'role.created', 'role')")
        .param("t", pharmacy.tenant())
        .update();

    long seen = asApp(grocer, db -> auditLog.count());
    int broken = asApp(grocer, db -> auditLog.chainBreaks(10).size());
    int paged =
        asApp(
            grocer,
            db ->
                auditLog
                    .page(
                        new AuditFilter(null, null, null, null, null, null),
                        AuditSearchService.SORTING.query(new PageParams(200, null, null)))
                    .size());
    long written =
        asApp(
            grocer,
            db -> {
              auditLog.append(
                  new AuditLogRepository.NewEntry(
                      Instant.parse("2026-12-17T09:00:00Z"),
                      null,
                      null,
                      null,
                      "role.created",
                      "role",
                      null,
                      null,
                      null,
                      null));
              return db.sql("select count(*) from audit_log where tenant_id = :t")
                  .param("t", grocer)
                  .query(Long.class)
                  .single();
            });

    assertThat(seen).isZero();
    assertThat(broken).as("the check sees only the grocer's own chain").isZero();
    assertThat(paged).isZero();
    assertThat(written).as("the grocer's own entry, in the grocer's chain").isEqualTo(1);
    assertThat(
            owner
                .sql("select count(*) from audit_log where tenant_id = :t")
                .param("t", pharmacy.tenant())
                .query(Long.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void rolesAnotherShopFindsNoneOfThisShopsGrants() {
    List<UUID> branches =
        asApp(
            grocer,
            db -> userRoles.branchesWithPermission(pharmacyManager, "sale.discount.override"));
    List<RoleAssignment> held = asApp(grocer, db -> userRoles.assignmentsOf(pharmacyManager));
    boolean exists = asApp(grocer, db -> userRoles.userExists(pharmacyManager));
    Optional<Boolean> active = asApp(grocer, db -> userRoles.active(pharmacyManager));
    int managers = asApp(grocer, db -> userRoles.everyBranchUserManagers());
    boolean removed =
        asApp(
            grocer,
            db ->
                userRoles.remove(
                    pharmacyManager, new RoleAssignment(pharmacyRole("Manager"), null)));

    assertThat(branches).isEmpty();
    assertThat(held).isEmpty();
    assertThat(exists).isFalse();
    assertThat(active).isEmpty();
    assertThat(managers).isZero();
    assertThat(removed).isFalse();
  }

  @Test
  void usersAnotherShopNeitherSeesNorChangesThisShopsPeople() {
    List<UUID> listed =
        asApp(
            grocer,
            db ->
                users
                    .page(
                        new UserFilter(null, null, null),
                        BranchScope.ALL,
                        UserService.SORTING.query(new PageParams(200, null, null)))
                    .stream()
                    .map(account -> account.id())
                    .toList());
    boolean found = asApp(grocer, db -> users.find(pharmacyManager).isPresent());
    int held = asApp(grocer, db -> users.heldRoles(List.of(pharmacyManager)).size());
    boolean renamed = asApp(grocer, db -> users.rename(pharmacyManager, 0, "Taken", null));
    boolean off = asApp(grocer, db -> users.deactivate(pharmacyManager, null));

    assertThat(listed).doesNotContain(pharmacyManager);
    assertThat(found).isFalse();
    assertThat(held).isZero();
    assertThat(renamed).isFalse();
    assertThat(off).isFalse();
  }

  @Test
  void roleLimitsAnotherShopNeitherSeesNorChangesThisShops() {
    UUID manager = pharmacyRole("Manager");
    owner
        .sql("insert into role_limit (tenant_id, role_id, discount_max_pct) values (:t, :r, 30)")
        .param("t", pharmacy.tenant())
        .param("r", manager)
        .update();

    List<UUID> listed =
        asApp(grocer, db -> roleLimits.all().stream().map(limits -> limits.roleId()).toList());
    boolean found = asApp(grocer, db -> roleLimits.of(manager).isPresent());
    int held = asApp(grocer, db -> roleLimits.heldIn(pharmacyManager, pharmacy.branch()).size());
    boolean saved = asApp(grocer, db -> roleLimits.save(manager, 1, RoleLimits.STRICTEST, null));

    assertThat(listed).doesNotContain(manager);
    assertThat(found).isFalse();
    assertThat(held).isZero();
    assertThat(saved).isFalse();
    // As a first save, it would be a row for the grocer's shop: the role isn't the grocer's, so
    // the foreign key refuses it (the service answers 404 before that).
    assertThatThrownBy(
            () -> asApp(grocer, db -> roleLimits.save(manager, 0, RoleLimits.STRICTEST, null)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void rolesRepositoryAnotherShopNeitherSeesNorChangesThisShops() {
    UUID manager = pharmacyRole("Manager");

    List<UUID> listed = asApp(grocer, db -> roles.all().stream().map(role -> role.id()).toList());
    boolean found = asApp(grocer, db -> roles.find(manager).isPresent());
    boolean taken = asApp(grocer, db -> roles.nameTaken("Manager", null));
    boolean changed =
        asApp(
            grocer,
            db -> roles.change(manager, 0, "Taken over", List.of(Permission.SALE_CREATE), null));

    assertThat(listed).doesNotContain(manager);
    assertThat(found).isFalse();
    assertThat(taken).isFalse();
    assertThat(changed).isFalse();
  }

  @Test
  void rolesRepositoryFindsOnlyItsOwnShopsBuiltInRoles() {
    // The grocer gets the built-in roles, as sign-up gives a new shop (BIZ-01); the pharmacy
    // doesn't. Seeding needs the shop set (TNT-02), and asApp rolls it back afterwards.
    Optional<UUID> own =
        asApp(
            grocer,
            db -> {
              tenants.seedReferenceData();
              return roles.builtIn("Owner");
            });
    Optional<UUID> foreign = asApp(pharmacy.tenant(), db -> roles.builtIn("Owner"));

    assertThat(own).isPresent();
    assertThat(foreign).isEmpty();
  }

  // ---- Endpoints, with another shop's token --------------------------------------------------

  @Test
  void anotherShopsTokenCantMakeACodeForThisShopsRegister() throws Exception {
    HttpResponse<String> made =
        send(
            "POST",
            "/api/v1/registers/" + pharmacy.register() + "/enrollment-codes",
            tokenWith(grocer, "device.manage"),
            null,
            null);

    assertThat(made.statusCode()).as(made.body()).isEqualTo(404);
    assertThat(
            owner
                .sql("select count(*) from device_enrollment where register_id = :r")
                .param("r", pharmacy.register())
                .query(Integer.class)
                .single())
        .isZero();
  }

  @Test
  void anotherShopsTokenReadsAndChangesOnlyItsOwnProfile() throws Exception {
    String grocers = tokenWith(grocer, "tenant.settings");

    HttpResponse<String> read = send("GET", "/api/v1/tenant", grocers, null, null);
    HttpResponse<String> changed =
        send("PUT", "/api/v1/tenant", grocers, "{\"name\":\"Hill Grocers Ltd\"}", "\"0\"");

    assertThat(read.statusCode()).isEqualTo(200);
    assertThat(read.body()).contains("Hill Grocers").doesNotContain("City Pharmacy");
    assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
    String pharmacyName =
        owner
            .sql("select name from tenant where id = :t")
            .param("t", pharmacy.tenant())
            .query(String.class)
            .single();
    assertThat(pharmacyName).isEqualTo("City Pharmacy & Mart");
    Optional<String> seenByTheGrocer =
        asApp(grocer, db -> tenants.profile().map(profile -> profile.name()));
    assertThat(seenByTheGrocer).hasValue("Hill Grocers Ltd");
  }

  @Test
  void anotherShopsTokenGetsNeitherThisShopsReceiptSettingsNorItsLogo() throws Exception {
    owner
        .sql("insert into receipt_settings (tenant_id, footer, version) values (:t, 'Pharmacy', 1)")
        .param("t", pharmacy.tenant())
        .update();
    owner
        .sql(
            "insert into tenant_logo (tenant_id, content_type, content, size_bytes, sha256)"
                + " values (:t, 'image/png', '\\x89504e47'::bytea, 4, repeat('a', 64))")
        .param("t", pharmacy.tenant())
        .update();
    String grocers = tokenWith(grocer, "tenant.settings");

    HttpResponse<String> settings = send("GET", "/api/v1/tenant/settings", grocers, null, null);
    HttpResponse<String> logo;
    try (HttpClient client = HttpClient.newHttpClient()) {
      logo =
          client.send(
              HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/tenant/logo"))
                  .header("Accept", "image/png, image/jpeg")
                  .header("Authorization", "Bearer " + grocers)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
    }
    HttpResponse<String> saved =
        send(
            "PUT",
            "/api/v1/tenant/settings",
            grocers,
            "{\"footer\":\"Grocer\",\"printLogo\":true,\"printCashier\":true,"
                + "\"printVatBreakdown\":true,\"printBarcode\":true,\"printQr\":false,"
                + "\"languages\":\"EN\",\"paperWidth\":\"80\",\"taxInvoicePaper\":\"A4\"}",
            "\"0\"");

    assertThat(settings.statusCode()).isEqualTo(200);
    assertThat(settings.body()).doesNotContain("Pharmacy");
    assertThat(settings.headers().firstValue("ETag")).hasValue("\"0\"");
    assertThat(logo.statusCode()).isEqualTo(404);
    assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
    String pharmacyFooter =
        owner
            .sql("select footer from receipt_settings where tenant_id = :t")
            .param("t", pharmacy.tenant())
            .query(String.class)
            .single();
    assertThat(pharmacyFooter).isEqualTo("Pharmacy");
  }

  @Test
  void receiptSettingsAndLogoRepositoriesAnotherShopNeitherSeesNorChangesThisShops() {
    owner
        .sql("insert into receipt_settings (tenant_id, footer, version) values (:t, 'Pharmacy', 1)")
        .param("t", pharmacy.tenant())
        .update();
    owner
        .sql(
            "insert into tenant_logo (tenant_id, content_type, content, size_bytes, sha256)"
                + " values (:t, 'image/png', '\\x89504e47'::bytea, 4, repeat('a', 64))")
        .param("t", pharmacy.tenant())
        .update();

    boolean settingsSeen = asApp(grocer, db -> receiptSettings.settings().isPresent());
    boolean changed =
        asApp(
            grocer,
            db ->
                receiptSettings.change(
                    1, com.devcity.retailos.tenancy.internal.model.ReceiptSettings.DEFAULTS, null));
    boolean logoSeen = asApp(grocer, db -> logos.logo().isPresent());
    boolean detailsSeen = asApp(grocer, db -> logos.details().isPresent());
    int grocersOwnLogos =
        asApp(
            grocer,
            db -> {
              logos.save("image/png", new byte[] {1}, "b".repeat(64), null);
              return db.sql("select count(*) from tenant_logo").query(Integer.class).single();
            });
    boolean ownSeen = asApp(pharmacy.tenant(), db -> receiptSettings.settings().isPresent());

    assertThat(settingsSeen).isFalse();
    assertThat(changed).isFalse();
    assertThat(logoSeen).isFalse();
    assertThat(detailsSeen).isFalse();
    assertThat(grocersOwnLogos).as("the grocer sees only the logo it stored").isEqualTo(1);
    assertThat(ownSeen).isTrue();
  }

  @Test
  void anotherShopCantMoveThisShopsStatus() {
    owner
        .sql("update tenant set status = 'ACTIVE', timezone = 'Asia/Dubai' where id = :t")
        .param("t", pharmacy.tenant())
        .update();

    boolean moved = asApp(grocer, db -> tenants.changeStatus("ACTIVE", "LOCKED"));
    Optional<String> zone = asApp(grocer, db -> tenants.timeZone());

    assertThat(moved).as("the grocer is on trial, and can't reach the pharmacy").isFalse();
    assertThat(zone).hasValue("Asia/Colombo");
    String pharmacyStatus =
        owner
            .sql("select status from tenant where id = :t")
            .param("t", pharmacy.tenant())
            .query(String.class)
            .single();
    assertThat(pharmacyStatus).isEqualTo("ACTIVE");
  }

  @Test
  void anotherShopCountsOnlyItsOwnPlanUsage() throws Exception {
    owner
        .sql("update tenant set plan = 'ENTERPRISE', status = 'ACTIVE' where id = :t")
        .param("t", pharmacy.tenant())
        .update();
    String grocers = tokenWith(grocer, "tenant.settings");

    HttpResponse<String> plan = send("GET", "/api/v1/tenant/plan", grocers, null, null);

    assertThat(plan.statusCode()).as(plan.body()).isEqualTo(200);
    assertThat(plan.body()).contains("\"plan\":\"LITE\"").doesNotContain("ENTERPRISE");
    int grocersBranches = asApp(grocer, db -> branchRepository.openBranches());
    Map<UUID, Integer> grocersRegisters =
        asApp(grocer, db -> branchRepository.activeRegistersByBranch());
    long grocersUsers = asApp(grocer, db -> users.activeCount());
    String grocersPlan = asApp(grocer, db -> tenants.planState(false).orElseThrow().plan());
    long ownBranches =
        owner
            .sql("select count(*) from branch where tenant_id = :t")
            .param("t", grocer)
            .query(Long.class)
            .single();
    long ownUsers =
        owner
            .sql("select count(*) from app_user where tenant_id = :t and active")
            .param("t", grocer)
            .query(Long.class)
            .single();
    assertThat(grocersBranches).isEqualTo(ownBranches);
    assertThat(grocersRegisters).doesNotContainKey(pharmacy.branch());
    assertThat(grocersUsers).isEqualTo(ownUsers);
    assertThat(grocersPlan).isEqualTo("LITE");
  }

  @Test
  void anotherShopsTokenSwitchesOnlyItsOwnModules() throws Exception {
    String grocers = tokenWith(grocer, "tenant.modules");

    HttpResponse<String> off =
        send("PUT", "/api/v1/tenant/modules/PHARMACY", grocers, "{\"enabled\":false}", null);
    HttpResponse<String> on =
        send("PUT", "/api/v1/tenant/modules/GROCERY", grocers, "{\"enabled\":true}", null);

    assertThat(off.statusCode()).as(off.body()).isEqualTo(200);
    assertThat(on.statusCode()).as(on.body()).isEqualTo(200);
    List<String> pharmacyModules =
        owner
            .sql(
                "select module_key || ' ' || enabled from tenant_module where tenant_id = :t"
                    + " order by module_key")
            .param("t", pharmacy.tenant())
            .query(String.class)
            .list();
    assertThat(pharmacyModules).containsExactly("PHARMACY true");
    List<String> grocersOwn = asApp(grocer, db -> tenants.enabledModules());
    assertThat(grocersOwn).containsExactly("GROCERY");
    boolean switchedAgain = asApp(grocer, db -> tenants.switchModule("GROCERY", true, null));
    assertThat(switchedAgain).as("already on: nothing changes").isFalse();
  }

  @Test
  void anotherShopsTokenSeesAndRecordsOnlyItsOwnOnboarding() throws Exception {
    owner
        .sql(
            "insert into onboarding_step (tenant_id, step, status) values (:t, 'BUSINESS', 'DONE')")
        .param("t", pharmacy.tenant())
        .update();
    String grocers = tokenWith(grocer, "tenant.settings");

    HttpResponse<String> read = send("GET", "/api/v1/onboarding", grocers, null, null);
    HttpResponse<String> recorded =
        send("PUT", "/api/v1/onboarding/TAX", grocers, "{\"status\":\"SKIPPED\"}", null);

    assertThat(read.statusCode()).isEqualTo(200);
    assertThat(read.body()).contains("\"next\":\"BUSINESS\"");
    assertThat(recorded.statusCode()).as(recorded.body()).isEqualTo(200);
    List<String> pharmacySteps =
        owner
            .sql("select step || ' ' || status from onboarding_step where tenant_id = :t")
            .param("t", pharmacy.tenant())
            .query(String.class)
            .list();
    assertThat(pharmacySteps).containsExactly("BUSINESS DONE");
    int seenByTheGrocer = asApp(grocer, db -> onboarding.recorded().size());
    int seenByItsShop = asApp(pharmacy.tenant(), db -> onboarding.recorded().size());
    assertThat(seenByTheGrocer).as("only its own TAX step").isEqualTo(1);
    assertThat(seenByItsShop).isEqualTo(1);
  }

  @Test
  void anotherShopsTokenListsNoneOfThisShopsDevices() throws Exception {
    UUID device =
        owner
            .sql(
                "insert into device (tenant_id, register_id, platform, public_key)"
                    + " values (:t, :r, 'WINDOWS', 'key') returning id")
            .param("t", pharmacy.tenant())
            .param("r", pharmacy.register())
            .query(UUID.class)
            .single();
    owner
        .sql(
            "insert into device_heartbeat (tenant_id, device_id, at, queue_depth)"
                + " values (:t, :d, now(), 4)")
        .param("t", pharmacy.tenant())
        .param("d", device)
        .update();
    String grocerDevices = tokenWith(grocer, "device.manage");

    HttpResponse<String> listed = send("GET", "/api/v1/devices", grocerDevices, null, null);
    HttpResponse<String> one = send("GET", "/api/v1/devices/" + device, grocerDevices, null, null);
    int devices = asApp(grocer, db -> deviceRepository.current().size());
    boolean found = asApp(grocer, db -> deviceRepository.one(device).isPresent());
    int beats = asApp(grocer, db -> heartbeats.recent(device, 10).size());
    boolean register =
        asApp(
            grocer,
            db ->
                tenants.activeRegisters().stream()
                    .anyMatch(r -> r.id().equals(pharmacy.register())));

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(listed.body()).doesNotContain(device.toString());
    assertThat(one.statusCode()).as(one.body()).isEqualTo(404);
    assertThat(devices).isZero();
    assertThat(found).isFalse();
    assertThat(beats).isZero();
    assertThat(register).isFalse();
  }

  @Test
  void anotherShopsTokenCantLockOrUnlockThisShopsDevice() throws Exception {
    UUID device =
        owner
            .sql(
                "insert into device (tenant_id, register_id, platform, public_key, status)"
                    + " values (:t, :r, 'WINDOWS', 'key', 'LOCKED') returning id")
            .param("t", pharmacy.tenant())
            .param("r", pharmacy.register())
            .query(UUID.class)
            .single();
    String grocerDevices = tokenWith(grocer, "device.manage");
    String why = "{\"reason\":\"Not yours\"}";

    HttpResponse<String> unlocked =
        send("POST", "/api/v1/devices/" + device + "/unlock", grocerDevices, why, null);
    HttpResponse<String> locked =
        send("POST", "/api/v1/devices/" + device + "/lock", grocerDevices, why, null);

    assertThat(unlocked.statusCode()).as(unlocked.body()).isEqualTo(404);
    assertThat(locked.statusCode()).as(locked.body()).isEqualTo(404);
    assertThat(
            owner
                .sql("select status from device where id = :id")
                .param("id", device)
                .query(String.class)
                .single())
        .isEqualTo("LOCKED");
  }

  @Test
  void enrollmentsAnotherShopNeitherSeesNorEndsThisShopsCodes() {
    owner
        .sql(
            "insert into device_enrollment (tenant_id, register_id, code_hash, expires_at)"
                + " values (:t, :r, :h, now() + interval '15 minutes')")
        .param("t", pharmacy.tenant())
        .param("r", pharmacy.register())
        .param("h", "pharmacy-code-" + UUID.randomUUID())
        .update();
    Instant now = Instant.now();

    int working = asApp(grocer, db -> enrollments.working(pharmacy.register(), now));
    int ended = asApp(grocer, db -> enrollments.expireUnused(pharmacy.register(), now));

    UUID code =
        owner
            .sql("select id from device_enrollment where register_id = :r")
            .param("r", pharmacy.register())
            .query(UUID.class)
            .single();
    boolean used = asApp(grocer, db -> enrollments.use(code, now));
    owner
        .sql(
            "insert into device (tenant_id, register_id, platform, public_key)"
                + " values (:t, :r, 'WINDOWS', 'pharmacy-key')")
        .param("t", pharmacy.tenant())
        .param("r", pharmacy.register())
        .update();
    int retired = asApp(grocer, db -> deviceRepository.retireCurrent(pharmacy.register()));

    assertThat(working).isZero();
    assertThat(ended).isZero();
    assertThat(used).isFalse();
    UUID pharmacyDevice =
        owner
            .sql("select id from device where register_id = :r")
            .param("r", pharmacy.register())
            .query(UUID.class)
            .single();
    boolean credential =
        asApp(grocer, db -> deviceRepository.credential(pharmacyDevice).isPresent());

    assertThat(retired).isZero();
    assertThat(credential).isFalse();
    assertThat(
            owner
                .sql("select status from device where register_id = :r")
                .param("r", pharmacy.register())
                .query(String.class)
                .single())
        .isEqualTo("ACTIVE");
    int own = asApp(pharmacy.tenant(), db -> enrollments.working(pharmacy.register(), now));
    assertThat(own).as("the pharmacy's own code still works").isEqualTo(1);
  }

  @Test
  void heartbeatsAnotherShopNeitherAddsToNorDeletesThisShops() {
    UUID device =
        owner
            .sql(
                "insert into device (tenant_id, register_id, platform, public_key, app_version)"
                    + " values (:t, :r, 'WINDOWS', 'key', '1.5.0') returning id")
            .param("t", pharmacy.tenant())
            .param("r", pharmacy.register())
            .query(UUID.class)
            .single();
    owner
        .sql(
            "insert into device_heartbeat (tenant_id, device_id, at, queue_depth)"
                + " values (:t, :d, now() - interval '30 days', 0)")
        .param("t", pharmacy.tenant())
        .param("d", device)
        .update();
    Instant now = Instant.now();

    boolean added =
        asApp(
            grocer,
            db ->
                heartbeats.add(
                    device, now, "9.9.9", new Heartbeat(1, 0, "OK", 1L, null, null, null), 0L));
    boolean seen = asApp(grocer, db -> deviceRepository.seen(device, now, "9.9.9"));
    int deleted = asApp(grocer, db -> heartbeats.deleteBefore(now));

    assertThat(added).isFalse();
    assertThat(seen).isFalse();
    assertThat(deleted).isZero();
    assertThat(
            owner
                .sql("select count(*) from device_heartbeat where device_id = :d")
                .param("d", device)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(
            owner
                .sql(
                    "select coalesce(app_version, '') || ' ' || (last_seen_at is null)"
                        + " from device where id = :d")
                .param("d", device)
                .query(String.class)
                .single())
        .isEqualTo("1.5.0 true");
  }

  @Test
  void anotherShopsTokenReachesNoneOfThisShopsCategoriesOrBrands() throws Exception {
    UUID medicine = pharmacy.category();
    UUID panadol =
        owner
            .sql("select id from brand where tenant_id = :t and name = 'Panadol'")
            .param("t", pharmacy.tenant())
            .query(UUID.class)
            .single();
    String grocerEditor = tokenWith(grocer, "catalog.edit");

    HttpResponse<String> listed = send("GET", "/api/v1/categories", grocerEditor, null, null);
    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/categories/" + medicine,
            grocerEditor,
            "{\"name\":\"Taken\",\"archived\":false}",
            "\"0\"");
    HttpResponse<String> under =
        send(
            "POST",
            "/api/v1/categories",
            grocerEditor,
            "{\"name\":\"Tablets\",\"parentId\":\"" + medicine + "\"}",
            null);
    HttpResponse<String> ordered =
        send(
            "PUT",
            "/api/v1/categories/order",
            grocerEditor,
            "{\"ids\":[\"" + medicine + "\"]}",
            null);
    HttpResponse<String> brandList = send("GET", "/api/v1/brands", grocerEditor, null, null);
    HttpResponse<String> brandChanged =
        send(
            "PUT",
            "/api/v1/brands/" + panadol,
            grocerEditor,
            "{\"name\":\"Taken\",\"archived\":true}",
            "\"0\"");
    HttpResponse<String> brandAdded =
        send("POST", "/api/v1/brands", grocerEditor, "{\"name\":\"Panadol\"}", null);

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(listed.body()).doesNotContain(medicine.toString());
    assertThat(changed.statusCode()).isEqualTo(404);
    assertThat(under.statusCode()).as(under.body()).isEqualTo(400);
    assertThat(ordered.statusCode()).as(ordered.body()).isEqualTo(400);
    assertThat(brandList.statusCode()).isEqualTo(200);
    assertThat(brandList.body()).doesNotContain(panadol.toString());
    assertThat(brandChanged.statusCode()).isEqualTo(404);
    // The pharmacy's Panadol doesn't take the name in the grocer's shop.
    assertThat(brandAdded.statusCode()).as(brandAdded.body()).isEqualTo(201);
  }

  @Test
  void anotherShopsTokenReachesNoneOfThisShopsUnitsOrPacks() throws Exception {
    UUID strip = pharmacy.unit();
    String packs = "/api/v1/skus/" + pharmacySku() + "/unit-conversions";
    String grocerEditor = tokenWith(grocer, "catalog.edit");

    HttpResponse<String> listed = send("GET", "/api/v1/units", grocerEditor, null, null);
    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/units/" + strip,
            grocerEditor,
            "{\"name\":\"Taken\",\"symbol\":\"t\",\"decimals\":0,\"archived\":true}",
            "\"0\"");
    HttpResponse<String> read = send("GET", packs, grocerEditor, null, null);
    HttpResponse<String> set = send("PUT", packs, grocerEditor, "{\"packs\":[]}", "\"0\"");
    HttpResponse<String> added =
        send(
            "POST",
            "/api/v1/units",
            grocerEditor,
            "{\"name\":\"Strip\",\"symbol\":\"str\",\"decimals\":0}",
            null);

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(listed.body()).doesNotContain(strip.toString());
    assertThat(changed.statusCode()).isEqualTo(404);
    assertThat(read.statusCode()).isEqualTo(404);
    assertThat(set.statusCode()).isEqualTo(404);
    // The pharmacy's Strip doesn't take the name in the grocer's shop.
    assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
  }

  @Test
  void anotherShopsTokenReachesNoneOfThisShopsBranches() throws Exception {
    String grocerAdmin = tokenWith(grocer, "tenant.settings", "device.manage");
    String branch = "/api/v1/branches/" + pharmacy.branch();

    HttpResponse<String> listed = send("GET", "/api/v1/branches", grocerAdmin, null, null);
    HttpResponse<String> changed =
        send("PUT", branch, grocerAdmin, "{\"name\":\"Taken\"}", "\"0\"");
    HttpResponse<String> registers = send("GET", branch + "/registers", grocerAdmin, null, null);
    HttpResponse<String> addedRegister =
        send("POST", branch + "/registers", grocerAdmin, "{\"code\":\"R09\"}", null);
    HttpResponse<String> changedRegister =
        send(
            "PUT",
            "/api/v1/registers/" + pharmacy.register(),
            grocerAdmin,
            "{\"active\":false}",
            "\"0\"");
    HttpResponse<String> addedBranch =
        send(
            "POST", "/api/v1/branches", grocerAdmin, "{\"code\":\"CMB01\",\"name\":\"Own\"}", null);

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(listed.body()).doesNotContain(pharmacy.branch().toString());
    assertThat(changed.statusCode()).isEqualTo(404);
    assertThat(registers.statusCode()).isEqualTo(404);
    assertThat(addedRegister.statusCode()).isEqualTo(404);
    assertThat(changedRegister.statusCode()).isEqualTo(404);
    // The pharmacy's CMB01 doesn't take the code in the grocer's shop.
    assertThat(addedBranch.statusCode()).as(addedBranch.body()).isEqualTo(201);
  }

  @Test
  void anotherShopsAuditorSeesNoneOfThisShopsEntries() throws Exception {
    owner
        .sql(
            "insert into audit_log (tenant_id, occurred_at, action, entity)"
                + " values (:t, now(), 'role.created', 'pharmacy_only')")
        .param("t", pharmacy.tenant())
        .update();

    HttpResponse<String> own =
        send("GET", "/api/v1/audit", tokenWith(pharmacy.tenant(), "audit.view"), null, null);
    HttpResponse<String> foreign =
        send("GET", "/api/v1/audit", tokenWith(grocer, "audit.view"), null, null);

    assertThat(own.statusCode()).as(own.body()).isEqualTo(200);
    assertThat(own.body()).contains("pharmacy_only");
    assertThat(foreign.statusCode()).as(foreign.body()).isEqualTo(200);
    assertThat(foreign.body()).doesNotContain("pharmacy_only");
  }

  @Test
  void anotherShopsTokenReachesNoneOfThisShopsPeople() throws Exception {
    String grocerAdmin = adminToken(grocer);
    String person = "/api/v1/users/" + pharmacyManager;

    HttpResponse<String> listed = send("GET", "/api/v1/users", grocerAdmin, null, null);
    HttpResponse<String> one = send("GET", person, grocerAdmin, null, null);
    HttpResponse<String> changed =
        send("PUT", person, grocerAdmin, "{\"fullName\":\"Taken\",\"roles\":[]}", "\"0\"");
    HttpResponse<String> off = send("POST", person + "/deactivate", grocerAdmin, null, null);
    HttpResponse<String> pin =
        send("PUT", person + "/pin", grocerAdmin, "{\"pin\":\"4831\"}", null);
    HttpResponse<String> added =
        send(
            "POST",
            "/api/v1/users",
            grocerAdmin,
            "{\"fullName\":\"Mole\",\"roles\":[{\"roleId\":\"%s\"}]}"
                .formatted(pharmacyRole("Manager")),
            null);

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(listed.body()).doesNotContain(pharmacyManager.toString());
    assertThat(one.statusCode()).isEqualTo(404);
    assertThat(changed.statusCode()).isEqualTo(404);
    assertThat(off.statusCode()).isEqualTo(404);
    assertThat(pin.statusCode()).isEqualTo(404);
    assertThat(added.statusCode()).as(added.body()).isEqualTo(400);
    assertThat(added.body()).contains("roles[0].roleId");
    assertThat(
            owner
                .sql(
                    "select full_name || active::text || (pin_hash is null)::text from app_user"
                        + " where id = :u")
                .param("u", pharmacyManager)
                .query(String.class)
                .single())
        .isEqualTo("Nimal Pereratruetrue");
  }

  @Test
  void anotherShopsTokenNeitherSeesNorChangesThisShopsRoleLimits() throws Exception {
    UUID manager = pharmacyRole("Manager");
    String grocerAdmin = adminToken(grocer);

    HttpResponse<String> listed = send("GET", "/api/v1/role-limits", grocerAdmin, null, null);
    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/role-limits/" + manager,
            grocerAdmin,
            "{\"discountMaxPct\":\"100\",\"discountAbove\":\"PIN\"}",
            "\"0\"");

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(listed.body()).doesNotContain(manager.toString());
    assertThat(changed.statusCode()).as(changed.body()).isEqualTo(404);
    assertThat(
            owner
                .sql("select count(*) from role_limit where role_id = :r")
                .param("r", manager)
                .query(Integer.class)
                .single())
        .isZero();
  }

  @Test
  void anotherShopsTokenNeitherSeesNorChangesThisShopsRoles() throws Exception {
    UUID manager = pharmacyRole("Manager");
    String grocerAdmin = adminToken(grocer);

    HttpResponse<String> listed = send("GET", "/api/v1/roles", grocerAdmin, null, null);
    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/roles/" + manager,
            grocerAdmin,
            "{\"name\":\"Taken over\",\"permissions\":[\"sale.create\"]}",
            "\"0\"");
    HttpResponse<String> made =
        send(
            "POST",
            "/api/v1/roles",
            grocerAdmin,
            "{\"name\":\"Manager\",\"permissions\":[\"sale.create\"]}",
            null);

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(listed.body()).doesNotContain(manager.toString());
    assertThat(changed.statusCode()).as(changed.body()).isEqualTo(404);
    // The pharmacy's Manager doesn't make the name taken in the grocer's shop.
    assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
    assertThat(
            owner
                .sql("select name from role where tenant_id = :t and id = :id")
                .param("t", pharmacy.tenant())
                .param("id", manager)
                .query(String.class)
                .single())
        .isEqualTo("Manager");
    assertThat(
            owner
                .sql("select count(*) from role where tenant_id = :t and name = 'Manager'")
                .param("t", grocer)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  UUID pharmacyRole(String name) {
    return owner
        .sql("select id from role where tenant_id = :t and name = :name")
        .param("t", pharmacy.tenant())
        .param("name", name)
        .query(UUID.class)
        .single();
  }

  /** A token for someone of the shop who manages users and sells, in every branch. */
  String adminToken(UUID shop) {
    return tokenWith(shop, "user.manage", "sale.create");
  }

  /** A token for someone of the shop with these permissions, in every branch. */
  String tokenWith(UUID shop, String... permissions) {
    UUID someone =
        owner
            .sql("insert into app_user (tenant_id, full_name) values (:t, 'Admin') returning id")
            .param("t", shop)
            .query(UUID.class)
            .single();
    UUID role =
        owner
            .sql("insert into role (tenant_id, name) values (:t, :name) returning id")
            .param("t", shop)
            .param("name", "Role " + UUID.randomUUID())
            .query(UUID.class)
            .single();
    for (String permission : permissions) {
      owner
          .sql(
              "insert into role_permission (tenant_id, role_id, permission)"
                  + " values (:t, :r, :p)")
          .param("t", shop)
          .param("r", role)
          .param("p", permission)
          .update();
    }
    owner
        .sql("insert into user_role (tenant_id, user_id, role_id) values (:t, :u, :r)")
        .param("t", shop)
        .param("u", someone)
        .param("r", role)
        .update();
    int version =
        owner
            .sql("select token_version from app_user where id = :id")
            .param("id", someone)
            .query(Integer.class)
            .single();
    return tokens
        .issue(new AccessTokens.Subject(someone, shop, null, null, List.of(), version))
        .value();
  }

  HttpResponse<String> send(String method, String path, String token, String body, String ifMatch)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    if (body != null) {
      request.header("Content-Type", "application/json");
    }
    if (ifMatch != null) {
      request.header("If-Match", ifMatch);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  @Test
  void anotherShopsTokenListsNoneOfThisShopsBrands() throws Exception {
    HttpResponse<String> own = get("/api/v1/test-isolation/brands", pharmacy.tenant());
    HttpResponse<String> foreign = get("/api/v1/test-isolation/brands", grocer);

    assertThat(own.statusCode()).as(own.body()).isEqualTo(200);
    assertThat(JSON.readTree(own.body()).toString()).contains("Panadol");
    assertThat(foreign.statusCode()).as(foreign.body()).isEqualTo(200);
    assertThat(JSON.readTree(foreign.body())).isEmpty();
  }

  /** A GET with a token for someone at the shop. */
  HttpResponse<String> get(String path, UUID shop) throws Exception {
    // Someone of the shop, with their current token version (AUTN-12).
    UUID someone =
        owner
            .sql("insert into app_user (tenant_id, full_name) values (:t, 'Someone') returning id")
            .param("t", shop)
            .query(UUID.class)
            .single();
    String token =
        tokens.issue(new AccessTokens.Subject(someone, shop, null, null, List.of(), 0)).value();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  static NewStockMovement receipt(UUID batch, UUID recordedBy) {
    return new NewStockMovement(
        batch,
        "RECEIPT",
        Quantity.of("10"),
        Money.of("42.5"),
        "TEST",
        UUID.randomUUID(),
        null,
        Instant.parse("2026-12-15T09:00:00Z"),
        recordedBy);
  }
}
