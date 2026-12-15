package com.devcity.retailos;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.platform.cache.TenantCacheKeys;
import com.devcity.retailos.platform.event.DomainEvent;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.NotVersioned;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.cache.annotation.CacheConfig;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * SET-06: the architecture rules from the developer guide and "Layers inside a module" (ADR-015),
 * written once so {@link ArchitectureTest} runs them on the real code and {@link
 * ArchitectureGuardTest} proves each one fails on a bad example.
 *
 * <p>{@code root} is the package whose direct sub-packages are modules ({@code
 * com.devcity.retailos}). Every rule allows an empty code base, so rules for layers that don't
 * exist yet still pass.
 */
final class ArchitectureRules {

  private static final Set<String> FLOATING_POINT =
      Set.of("double", "float", "java.lang.Double", "java.lang.Float");
  private static final String PLATFORM = "platform";

  private ArchitectureRules() {}

  /** Every rule by a short, stable name (used in test names and by the guard test). */
  static Map<String, ArchRule> all(String root) {
    Map<String, ArchRule> rules = new LinkedHashMap<>();
    rules.put("no-floating-point", noFloatingPoint());
    rules.put("no-system-clock", noSystemClock(root));
    rules.put("no-other-module-internals", noOtherModuleInternals(root));
    rules.put("other-modules-only-from-services", otherModulesOnlyFromServices(root));
    rules.put("web-skips-no-layer", webSkipsNoLayer());
    rules.put("service-has-no-http", serviceHasNoHttp());
    rules.put("repository-calls-no-upper-layer", repositoryCallsNoUpperLayer());
    rules.put("model-calls-no-layer", modelCallsNoLayer());
    rules.put("controllers-in-web", controllersInWeb());
    rules.put("updates-need-if-match", updatesNeedIfMatch());
    rules.put("endpoints-declare-access", endpointsDeclareAccess());
    rules.put("known-permissions", knownPermissions());
    rules.put("services-in-service", servicesInService());
    rules.put("repositories-in-repository", repositoriesInRepository());
    rules.put("entities-in-model", entitiesInModel());
    rules.put("module-api-is-interface", moduleApiIsInterface(root));
    rules.put("events-are-records", eventsAreRecords());
    rules.put("events-are-domain-events", eventsAreDomainEvents());
    rules.put("listeners-are-module-listeners", listenersAreModuleListeners());
    rules.put("module-listeners-have-an-id", moduleListenersHaveAnId());
    rules.put("scheduled-jobs-are-locked", scheduledJobsAreLocked());
    rules.put("cache-keys-carry-the-shop", cacheKeysCarryTheShop());
    rules.put("no-field-injection", noFieldInjection());
    rules.put("no-setter-injection", noSetterInjection());
    return rules;
  }

  // ---- INV-03: money and quantities ------------------------------------------------------------

  static ArchRule noFloatingPoint() {
    return classes()
        .should(
            new ArchCondition<JavaClass>(
                "not use double or float in fields, parameters or return types") {
              @Override
              public void check(JavaClass type, ConditionEvents events) {
                type.getFields().stream()
                    .filter(field -> isFloatingPoint(field.getRawType()))
                    .forEach(field ->
                        events.add(
                            SimpleConditionEvent.violated(
                                field,
                                field.getFullName() + " is " + field.getRawType().getName())));
                type.getCodeUnits().stream()
                    .filter(unit -> !unit.getModifiers().contains(JavaModifier.SYNTHETIC))
                    .filter(ArchitectureRules::usesFloatingPoint)
                    .forEach(unit ->
                        events.add(
                            SimpleConditionEvent.violated(
                                unit, unit.getFullName() + " takes or returns double/float")));
              }
            })
        .because(
            "money and quantities are BigDecimal (Money, Quantity), never double or float (INV-03)")
        .allowEmptyShould(true);
  }

  private static boolean usesFloatingPoint(JavaCodeUnit unit) {
    return isFloatingPoint(unit.getRawReturnType())
        || unit.getRawParameterTypes().stream().anyMatch(ArchitectureRules::isFloatingPoint);
  }

  private static boolean isFloatingPoint(JavaClass type) {
    return FLOATING_POINT.contains(type.getName());
  }

  // ---- INV-15: clock and business date ---------------------------------------------------------

  /** java.time types whose {@code now()} reads the computer's clock and time zone. */
  private static final Set<String> NOW_TYPES =
      Set.of(
          "java.time.Instant",
          "java.time.LocalDate",
          "java.time.LocalDateTime",
          "java.time.LocalTime",
          "java.time.OffsetDateTime",
          "java.time.OffsetTime",
          "java.time.ZonedDateTime",
          "java.time.Year",
          "java.time.YearMonth",
          "java.time.MonthDay");

  /** Other ways to read the computer's clock or time zone: "owner#method". */
  private static final Set<String> SYSTEM_CLOCK_METHODS =
      Set.of(
          "java.time.Clock#systemUTC",
          "java.time.Clock#systemDefaultZone",
          "java.time.Clock#system",
          "java.time.ZoneId#systemDefault",
          "java.util.TimeZone#getDefault",
          "java.lang.System#currentTimeMillis");

  static ArchRule noSystemClock(String root) {
    DescribedPredicate<JavaAccess<?>> systemClock =
        DescribedPredicate.describe(
            "the computer's clock or time zone",
            access -> {
              String owner = access.getTarget().getOwner().getName();
              String name = access.getTarget().getName();
              return (NOW_TYPES.contains(owner) && name.equals("now"))
                  || SYSTEM_CLOCK_METHODS.contains(owner + "#" + name);
            });
    return noClasses()
        .that()
        .resideOutsideOfPackages(root + ".platform.time..", root + ".platform.id..")
        .should()
        .accessTargetWhere(systemClock)
        .because(
            "the time comes from BusinessCalendar, so tests can fix it, and business dates follow"
                + " the business time zone, not the server's (CORE-03, INV-15)")
        .allowEmptyShould(true);
  }

  // ---- INV-08: modules
  // ---------------------------------------------------------------------------

  static ArchRule noOtherModuleInternals(String root) {
    return classes()
        .should(
            new ArchCondition<JavaClass>("not use another module's internal package") {
              @Override
              public void check(JavaClass type, ConditionEvents events) {
                String own = moduleOf(root, type);
                if (own == null) {
                  return;
                }
                for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
                  JavaClass target = dependency.getTargetClass();
                  String other = moduleOf(root, target);
                  if (other != null
                      && !other.equals(own)
                      && target.getPackageName().startsWith(root + "." + other + ".internal")) {
                    events.add(
                        SimpleConditionEvent.violated(dependency, dependency.getDescription()));
                  }
                }
              }
            })
        .because("modules use each other only through the *Api, events and spi (INV-08)")
        .allowEmptyShould(true);
  }

  static ArchRule otherModulesOnlyFromServices(String root) {
    return classes()
        .that()
        .resideInAPackage("..internal..")
        .and()
        .resideOutsideOfPackage("..internal.service..")
        .should(
            new ArchCondition<JavaClass>("not use another business module") {
              @Override
              public void check(JavaClass type, ConditionEvents events) {
                String own = moduleOf(root, type);
                for (Dependency dependency : type.getDirectDependenciesFromSelf()) {
                  String other = moduleOf(root, dependency.getTargetClass());
                  if (other != null && !other.equals(own) && !other.equals(PLATFORM)) {
                    events.add(
                        SimpleConditionEvent.violated(dependency, dependency.getDescription()));
                  }
                }
              }
            })
        .because(
            "another module is called only from a service, through its *Api or events (ADR-015)")
        .allowEmptyShould(true);
  }

  /**
   * The module a class belongs to: the first package below {@code root}, or null outside any
   * module.
   */
  static String moduleOf(String root, JavaClass type) {
    String pkg = type.getPackageName();
    if (!pkg.startsWith(root + ".")) {
      return null;
    }
    String rest = pkg.substring(root.length() + 1);
    int dot = rest.indexOf('.');
    return dot < 0 ? rest : rest.substring(0, dot);
  }

  // ---- Layers inside a module (ADR-015) ---------------------------------------------------------

  static ArchRule webSkipsNoLayer() {
    return noClasses()
        .that()
        .resideInAPackage("..internal.web..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("..internal.repository..")
        .because("a controller calls one service method and never skips the service (ADR-015)")
        .allowEmptyShould(true);
  }

  static ArchRule serviceHasNoHttp() {
    DescribedPredicate<JavaClass> httpTypes =
        resideInAnyPackage(
                "..internal.web..",
                "jakarta.servlet..",
                "org.springframework.web.bind..",
                "org.springframework.web.server..")
            .or(belongToAnyOf(ResponseEntity.class, HttpStatus.class))
            .as("controllers or HTTP types");
    return noClasses()
        .that()
        .resideInAPackage("..internal.service..")
        .should()
        .dependOnClassesThat(httpTypes)
        .because(
            "services hold business rules and know nothing about HTTP requests, responses or status"
                + " codes (ADR-015)")
        .allowEmptyShould(true);
  }

  static ArchRule repositoryCallsNoUpperLayer() {
    return noClasses()
        .that()
        .resideInAPackage("..internal.repository..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("..internal.service..", "..internal.web..")
        .because(
            "repositories read and write the database and never call services or controllers"
                + " (ADR-015)")
        .allowEmptyShould(true);
  }

  static ArchRule modelCallsNoLayer() {
    return noClasses()
        .that()
        .resideInAPackage("..internal.model..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage("..internal.repository..", "..internal.service..", "..internal.web..")
        .because(
            "entities and value objects never call repositories, services or controllers (ADR-015)")
        .allowEmptyShould(true);
  }

  // ---- Naming and placement -------------------------------------------------------------------

  static ArchRule controllersInWeb() {
    return classes()
        .that()
        .areAnnotatedWith(RestController.class)
        .or()
        .areAnnotatedWith(Controller.class)
        .should()
        .resideInAPackage("..internal.web..")
        .andShould()
        .haveSimpleNameEndingWith("Controller")
        .because("controllers live in internal/web and are named *Controller (ADR-015)")
        .allowEmptyShould(true);
  }

  // ---- CORE-07: optimistic locking -----------------------------------------------------------

  static ArchRule updatesNeedIfMatch() {
    return methods()
        .that()
        .areAnnotatedWith(PutMapping.class)
        .or()
        .areAnnotatedWith(PatchMapping.class)
        .should(
            new ArchCondition<JavaMethod>(
                "take an ExpectedVersion from If-Match, or say why not with @NotVersioned") {
              @Override
              public void check(JavaMethod method, ConditionEvents events) {
                boolean versioned =
                    method.getRawParameterTypes().stream()
                        .anyMatch(type -> type.isEquivalentTo(ExpectedVersion.class));
                if (!versioned && !method.isAnnotatedWith(NotVersioned.class)) {
                  events.add(
                      SimpleConditionEvent.violated(
                          method, method.getFullName() + " has no ExpectedVersion parameter"));
                }
              }
            })
        .because(
            "PUT and PATCH require If-Match, so two people can't overwrite each other's changes"
                + " (CORE-07)")
        .allowEmptyShould(true);
  }

  // ---- AUTZ-04: who may call an endpoint
  // ---------------------------------------------------------

  static final DescribedPredicate<JavaMethod> ENDPOINT =
      DescribedPredicate.describe(
          "are endpoints",
          method ->
              (method.getOwner().isAnnotatedWith(RestController.class)
                      || method.getOwner().isAnnotatedWith(Controller.class))
                  && (method.isAnnotatedWith(RequestMapping.class)
                      || method.isAnnotatedWith(GetMapping.class)
                      || method.isAnnotatedWith(PostMapping.class)
                      || method.isAnnotatedWith(PutMapping.class)
                      || method.isAnnotatedWith(PatchMapping.class)
                      || method.isAnnotatedWith(DeleteMapping.class)));

  static ArchRule endpointsDeclareAccess() {
    return methods()
        .that(ENDPOINT)
        .should()
        .beAnnotatedWith(PreAuthorize.class)
        .because(
            "every endpoint says who may call it: hasPermission(where, 'permission'),"
                + " isAuthenticated() or permitAll() (AUTZ-04, security.html#rbac)")
        .allowEmptyShould(true);
  }

  static final java.util.regex.Pattern HAS_PERMISSION =
      java.util.regex.Pattern.compile("hasPermission\\([^,]+,\\s*'([^']*)'\\)");

  static ArchRule knownPermissions() {
    return methods()
        .that()
        .areAnnotatedWith(PreAuthorize.class)
        .should(
            new ArchCondition<JavaMethod>("name only permissions from the catalog") {
              @Override
              public void check(JavaMethod method, ConditionEvents events) {
                var found =
                    HAS_PERMISSION.matcher(method.getAnnotationOfType(PreAuthorize.class).value());
                while (found.find()) {
                  if (Permission.of(found.group(1)).isEmpty()) {
                    events.add(
                        SimpleConditionEvent.violated(
                            method,
                            method.getFullName() + " names no such permission: " + found.group(1)));
                  }
                }
              }
            })
        .because(
            "a permission that isn't in iam.Permission would refuse everyone (AUTZ-01, AUTZ-04)")
        .allowEmptyShould(true);
  }

  static ArchRule servicesInService() {
    return classes()
        .that()
        .areAnnotatedWith(Service.class)
        .should()
        .resideInAPackage("..internal.service..")
        .because("services live in internal/service (ADR-015)")
        .allowEmptyShould(true);
  }

  static ArchRule repositoriesInRepository() {
    return classes()
        .that()
        .areAnnotatedWith(Repository.class)
        .or()
        .areAssignableTo("org.springframework.data.repository.Repository")
        .should()
        .resideInAPackage("..internal.repository..")
        .andShould()
        .haveSimpleNameEndingWith("Repository")
        .because("repositories live in internal/repository and are named *Repository (ADR-015)")
        .allowEmptyShould(true);
  }

  static ArchRule entitiesInModel() {
    return classes()
        .that()
        .areAnnotatedWith("jakarta.persistence.Entity")
        .or()
        .areAnnotatedWith("jakarta.persistence.Embeddable")
        .should()
        .resideInAPackage("..internal.model..")
        .because("entities live in internal/model and are never handed to another module (ADR-015)")
        .allowEmptyShould(true);
  }

  static ArchRule moduleApiIsInterface(String root) {
    DescribedPredicate<JavaClass> inModuleRoot =
        DescribedPredicate.describe(
            "in a module's root package",
            type ->
                type.getPackageName().startsWith(root + ".")
                    && type.getPackageName().indexOf('.', root.length() + 1) < 0);
    return classes()
        .that(inModuleRoot)
        .and()
        .haveSimpleNameEndingWith("Api")
        .should()
        .beInterfaces()
        .because(
            "other modules see only the *Api interface; a service in internal/service implements it"
                + " (INV-08)")
        .allowEmptyShould(true);
  }

  static ArchRule eventsAreRecords() {
    return classes()
        .that()
        .resideInAPackage("..events..")
        .and()
        .doNotHaveSimpleName("package-info")
        .and()
        .areNotNestedClasses()
        .should(
            new ArchCondition<JavaClass>("be records") {
              @Override
              public void check(JavaClass type, ConditionEvents events) {
                boolean record =
                    type.getRawSuperclass().map(s -> s.isEquivalentTo(Record.class)).orElse(false);
                if (!record) {
                  events.add(
                      SimpleConditionEvent.violated(type, type.getName() + " is not a record"));
                }
              }
            })
        .because("events are immutable records (developer guide, Java conventions)")
        .allowEmptyShould(true);
  }

  // ---- CORE-12: domain events through the outbox ---------------------------------------------

  static ArchRule eventsAreDomainEvents() {
    return classes()
        .that()
        .resideInAPackage("..events..")
        .and()
        .doNotHaveSimpleName("package-info")
        .and()
        .areNotNestedClasses()
        .should()
        .implement(DomainEvent.class)
        .because(
            "every event carries an eventId, the key a listener uses to handle it only once"
                + " (CORE-12)")
        .allowEmptyShould(true);
  }

  static ArchRule listenersAreModuleListeners() {
    DescribedPredicate<JavaMethod> takesDomainEvent =
        DescribedPredicate.describe(
            "take a DomainEvent",
            method ->
                method.getRawParameterTypes().stream()
                    .anyMatch(type -> type.isAssignableTo(DomainEvent.class)));
    return noMethods()
        .that(takesDomainEvent)
        .should()
        .beAnnotatedWith(EventListener.class)
        .orShould()
        .beAnnotatedWith(TransactionalEventListener.class)
        .because(
            "a domain event is handled by an @ApplicationModuleListener: after the commit, in its"
                + " own transaction, retried from the outbox until it succeeds (CORE-12, ADR-007)")
        .allowEmptyShould(true);
  }

  // ---- TNT-03: the shop in caches
  // ----------------------------------------------------------------

  static ArchRule cacheKeysCarryTheShop() {
    return methods()
        .that()
        .areAnnotatedWith(Cacheable.class)
        .or()
        .areAnnotatedWith(CachePut.class)
        .or()
        .areAnnotatedWith(CacheEvict.class)
        .should(
            new ArchCondition<JavaMethod>("key their entries with TenantCacheKeys") {
              @Override
              public void check(JavaMethod method, ConditionEvents events) {
                String classGenerator =
                    method
                        .getOwner()
                        .tryGetAnnotationOfType(CacheConfig.class)
                        .map(CacheConfig::keyGenerator)
                        .orElse("");
                String key;
                String generator;
                if (method.isAnnotatedWith(Cacheable.class)) {
                  Cacheable cacheable = method.getAnnotationOfType(Cacheable.class);
                  key = cacheable.key();
                  generator = cacheable.keyGenerator();
                } else if (method.isAnnotatedWith(CachePut.class)) {
                  CachePut put = method.getAnnotationOfType(CachePut.class);
                  key = put.key();
                  generator = put.keyGenerator();
                } else {
                  CacheEvict evict = method.getAnnotationOfType(CacheEvict.class);
                  if (evict.allEntries()) {
                    return;
                  }
                  key = evict.key();
                  generator = evict.keyGenerator();
                }
                String used = generator.isEmpty() ? classGenerator : generator;
                if (!key.isEmpty() || !TenantCacheKeys.NAME.equals(used)) {
                  events.add(
                      SimpleConditionEvent.violated(
                          method,
                          method.getFullName()
                              + " keys its cache entries without TenantCacheKeys"));
                }
              }
            })
        .because(
            "a cache key carries the shop, or one shop's cached rows would be served to another"
                + " (TNT-03, security.html#tenant-isolation)")
        .allowEmptyShould(true);
  }

  static ArchRule moduleListenersHaveAnId() {
    return methods()
        .that()
        .areAnnotatedWith(ApplicationModuleListener.class)
        .should(
            new ArchCondition<JavaMethod>("set a stable id") {
              @Override
              public void check(JavaMethod method, ConditionEvents events) {
                if (method.getAnnotationOfType(ApplicationModuleListener.class).id().isBlank()) {
                  events.add(
                      SimpleConditionEvent.violated(
                          method, method.getFullName() + " has no @ApplicationModuleListener id"));
                }
              }
            })
        .because(
            "the outbox stores which listener still owes an event by its id; without one it is the"
                + " method's signature, and a renamed method would strand its events (CORE-12)")
        .allowEmptyShould(true);
  }

  // ---- CORE-13: scheduled jobs ----------------------------------------------------------------

  static ArchRule scheduledJobsAreLocked() {
    return methods()
        .that()
        .areAnnotatedWith(Scheduled.class)
        .should()
        .beAnnotatedWith(SchedulerLock.class)
        .because(
            "every instance runs the scheduler; the ShedLock lock makes a job run on one of them at"
                + " a time (CORE-13)")
        .allowEmptyShould(true);
  }

  // ---- Constructor injection only -------------------------------------------------------------

  static ArchRule noFieldInjection() {
    return noFields()
        .should()
        .beAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
        .orShould()
        .beAnnotatedWith("org.springframework.beans.factory.annotation.Value")
        .orShould()
        .beAnnotatedWith("jakarta.inject.Inject")
        .orShould()
        .beAnnotatedWith("jakarta.annotation.Resource")
        .because(
            "dependencies come in through the constructor, so they are final and visible in tests")
        .allowEmptyShould(true);
  }

  static ArchRule noSetterInjection() {
    return noMethods()
        .should()
        .beAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
        .orShould()
        .beAnnotatedWith("jakarta.inject.Inject")
        .because("dependencies come in through the constructor, not setters")
        .allowEmptyShould(true);
  }

  /** All rule names, for parameterised tests. */
  static Stream<String> names() {
    return all("x").keySet().stream();
  }
}
