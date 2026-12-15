package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.platform.i18n.Messages;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Every permission, for the role editor (AUTZ-01): {@code GET /api/v1/permissions}, with each one's
 * area and its description in the caller's language. The same for every shop, and for every
 * signed-in person; who may change roles is checked where roles change (AUTZ-02).
 */
@RestController
class PermissionsController {

  private final Messages messages;

  PermissionsController(Messages messages) {
    this.messages = messages;
  }

  @GetMapping(path = "/api/v1/permissions", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated()")
  public List<PermissionView> permissions() {
    Locale language = Messages.currentLanguage();
    return Arrays.stream(Permission.values())
        .map(permission ->
            new PermissionView(
                permission,
                permission.area(),
                messages.get(language, "permission." + permission.key())))
        .toList();
  }

  /**
   * One permission.
   *
   * @param key its key, e.g. sale.create
   * @param area where it belongs in the role editor
   * @param description what it lets a person do, in the caller's language
   */
  record PermissionView(Permission key, Permission.Area area, String description) {}
}
