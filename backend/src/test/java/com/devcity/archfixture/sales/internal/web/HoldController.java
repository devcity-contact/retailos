package com.devcity.archfixture.sales.internal.web;

import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.NotVersioned;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bad (updates-need-if-match): {@code rename}, an update without If-Match. Bad
 * (endpoints-declare-access): {@code note}, with no {@code @PreAuthorize}. Bad (known-permissions):
 * {@code printed}, which names a permission that doesn't exist.
 */
@RestController
public class HoldController {

  @PutMapping("/holds/{id}/name")
  @PreAuthorize("hasPermission('any', 'sale.create')")
  public String rename(String name) {
    return name;
  }

  @PatchMapping("/holds/{id}")
  public String note(@RequestHeader("If-Match") ExpectedVersion expected, String note) {
    return note;
  }

  @PutMapping("/holds/{id}/printed")
  @PreAuthorize("hasPermission(#id, 'sale.reprint')")
  @NotVersioned("Marking a hold printed can't overwrite anyone's change")
  public String printed() {
    return "printed";
  }
}
