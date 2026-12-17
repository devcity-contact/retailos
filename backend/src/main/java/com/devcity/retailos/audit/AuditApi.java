package com.devcity.retailos.audit;

/**
 * Writing to the audit log (AUDT-01, ../Doc/security.html#audit): who did what, when, from which
 * device, and who approved it. Entries are append-only and hash-chained per shop (AUDT-02, INV-09).
 *
 * <pre>
 * audit.record(
 *     AuditEntry.of("role.changed", "role", role.id())
 *         .before(Map.of("name", old.name(), "permissions", old.permissions()))
 *         .after(Map.of("name", role.name(), "permissions", role.permissions())));
 * </pre>
 *
 * The entry is written in the caller's transaction, so it is there exactly when the action is: an
 * action rolled back leaves no entry. Its shop, and unless the entry says otherwise its actor and
 * device, come from the current request ({@code RequestContext}).
 */
public interface AuditApi {

  /**
   * Adds the entry to the current shop's chain.
   *
   * @throws IllegalStateException outside a shop
   */
  void record(AuditEntry entry);

  /**
   * Adds the entry once the caller's transaction has ended, committed or rolled back, in a
   * transaction of its own: for refusals and failures whose action throws, such as a wrong PIN or a
   * failed sign-in. Outside a transaction it is written at once. Its actor, device and time are
   * taken now. A failure to write it is logged, never thrown: the caller has already answered.
   *
   * @throws IllegalStateException outside a shop
   */
  void recordRegardless(AuditEntry entry);
}
