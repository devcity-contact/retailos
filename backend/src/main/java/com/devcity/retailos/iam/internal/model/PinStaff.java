package com.devcity.retailos.iam.internal.model;

import java.util.List;
import java.util.UUID;

/**
 * Someone who can sign in with a PIN on a register (REGA-04, screen R-02): their name, and the
 * names of the roles they hold at its branch. No PIN hash: the register checks the PIN with the
 * server.
 *
 * @param roles role names, at the branch or for every branch, sorted
 */
public record PinStaff(UUID userId, String fullName, List<String> roles) {}
