package com.devcity.archfixture.sales.internal.web;

import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.NotVersioned;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Bad (updates-need-if-match): an update without If-Match. The other two are fine. */
@RestController
public class HoldController {

  @PutMapping("/holds/{id}/name")
  public String rename(String name) {
    return name;
  }

  @PatchMapping("/holds/{id}")
  public String note(@RequestHeader("If-Match") ExpectedVersion expected, String note) {
    return note;
  }

  @PutMapping("/holds/{id}/printed")
  @NotVersioned("Marking a hold printed can't overwrite anyone's change")
  public String printed() {
    return "printed";
  }
}
