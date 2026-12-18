package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.internal.repository.UserRepository;
import com.devcity.retailos.tenancy.PlanLimit;
import com.devcity.retailos.tenancy.spi.UsageCounter;
import org.springframework.stereotype.Component;

/**
 * Counts the current shop's people for the plan's user limit (BIZ-06): those whose accounts are on.
 * A person turned off frees their place.
 */
@Component
class UserCounter implements UsageCounter {

  private final UserRepository users;

  UserCounter(UserRepository users) {
    this.users = users;
  }

  @Override
  public PlanLimit limit() {
    return PlanLimit.USERS;
  }

  @Override
  public long inUse() {
    return users.activeCount();
  }
}
