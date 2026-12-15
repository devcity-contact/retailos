package com.devcity.retailos.iam.internal.model;

import java.util.UUID;

/**
 * What a list of people asks for (AUTZ-07); each part is optional.
 *
 * @param branchId people who work there: a role for that branch or for every branch
 * @param status people in this state
 * @param text a part of the name or e-mail address, ignoring case
 */
public record UserFilter(UUID branchId, UserAccount.Status status, String text) {}
