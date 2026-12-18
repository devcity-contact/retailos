package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.platform.error.DomainException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The signed-in person's own profile (ADMA-01): what the admin app shows after a silent refresh,
 * which hands out only a token. Read as the token's shop, so row-level security keeps it to that
 * shop (INV-01).
 */
@Service
@Transactional(readOnly = true)
public class ProfileService {

  private final SignInRepository accounts;

  public ProfileService(SignInRepository accounts) {
    this.accounts = accounts;
  }

  /**
   * The person's name, e-mail, shop and branches.
   *
   * @throws DomainException {@code AUTH-001} when they are no longer an active person of the shop
   */
  public SignedInProfile me(UUID userId) {
    return accounts
        .profile(userId)
        .orElseThrow(() -> new DomainException(IamError.SIGN_IN_REQUIRED));
  }
}
