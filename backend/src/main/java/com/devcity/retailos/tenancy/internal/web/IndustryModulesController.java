package com.devcity.retailos.tenancy.internal.web;

import com.devcity.retailos.platform.web.NotVersioned;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.IndustryModule;
import com.devcity.retailos.tenancy.internal.service.IndustryModuleService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The owner switches an industry module on or off on screen A-80 (BIZ-05). The modules switched on
 * are listed by {@code GET /api/v1/tenant}, as {@code enabledModules}.
 */
@RestController
class IndustryModulesController {

  private final IndustryModuleService modules;

  IndustryModulesController(IndustryModuleService modules) {
    this.modules = modules;
  }

  /** Switches the module on or off; saving the state it already has changes nothing. */
  @PutMapping(
      path = "/api/v1/tenant/modules/{key}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.modules')")
  @NotVersioned(
      "The request is the module's whole state, on or off: sending it twice changes nothing, and"
          + " the last one saved wins")
  public ModuleView changeModule(
      @PathVariable IndustryModule key, @Valid @RequestBody ModuleChange request) {
    boolean enabled =
        modules.change(
            RequestContext.current().map(RequestContext::userId).orElse(null),
            key,
            request.enabled());
    return new ModuleView(key.name(), enabled);
  }

  /**
   * The module's new state.
   *
   * @param enabled on or off
   */
  record ModuleChange(@NotNull Boolean enabled) {}

  /**
   * A module's state.
   *
   * @param key PHARMACY or GROCERY
   * @param enabled whether it is switched on
   */
  record ModuleView(String key, boolean enabled) {}
}
