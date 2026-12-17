package com.devcity.retailos.audit.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.paging.PageParams;
import org.junit.jupiter.api.Test;

/** AUDT-04: the audit log pages newest recorded first, or by when it happened if asked. */
class AuditSearchSortingTest {

  @Test
  void newestRecordedFirstUnlessAskedOtherwise() {
    assertThat(AuditSearchService.SORTING.query(new PageParams(null, null, null)).orderBy())
        .startsWith("l.created_at DESC")
        .endsWith("l.seq DESC");
    assertThat(AuditSearchService.SORTING.query(new PageParams(null, null, "occurredAt")).orderBy())
        .startsWith("l.occurred_at ASC");
  }

  @Test
  void onlyTheListedFieldsSort() {
    assertThatThrownBy(() -> AuditSearchService.SORTING.query(new PageParams(null, null, "action")))
        .isInstanceOf(InvalidRequestException.class);
  }
}
