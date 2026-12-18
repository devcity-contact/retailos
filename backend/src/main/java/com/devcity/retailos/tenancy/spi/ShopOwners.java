package com.devcity.retailos.tenancy.spi;

import java.util.Locale;
import java.util.UUID;

/**
 * A new shop's owner (BIZ-01). Sign-up belongs to Tenancy, but accounts belong to Identity &amp;
 * access, which already depends on Tenancy: Identity &amp; access implements this, so the two
 * modules don't depend on each other both ways (INV-08).
 */
public interface ShopOwners {

  /**
   * Adds the owner of the shop being created, in the caller's transaction: an account with this
   * e-mail address and password, holding the built-in Owner role in every branch, that can't sign
   * in until the address is confirmed.
   *
   * @return the owner's id
   * @throws com.devcity.retailos.platform.error.InvalidRequestException {@code VAL-001}: {@code
   *     EMAIL_TAKEN} on {@code email} for an address another account has, in any shop; the password
   *     policy's field errors on {@code password}
   */
  UUID addOwner(String fullName, String email, String password);

  /**
   * E-mails the owner a link that confirms their address, once the new shop is committed; nothing
   * if one was sent within the last minute.
   */
  void sendEmailConfirmation(UUID tenantId, UUID ownerId, Locale language);

  /**
   * Confirms the owner's address with the token from the link: they can sign in from now on.
   *
   * @throws com.devcity.retailos.platform.error.DomainException {@code AUTH-009} for a link that is
   *     unknown, used, replaced or expired
   */
  void confirmEmail(String token);
}
