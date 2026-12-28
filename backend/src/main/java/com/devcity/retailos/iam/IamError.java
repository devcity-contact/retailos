package com.devcity.retailos.iam;

import com.devcity.retailos.platform.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** The identity module's error codes (../Doc/modules.html#errors). */
public enum IamError implements ErrorCode {

  /** No access token, or one that is expired, changed, unknown or not ours (AUTN-05). */
  SIGN_IN_REQUIRED("AUTH-001", HttpStatus.UNAUTHORIZED),

  /**
   * The signed-in person lacks the permission an endpoint needs, there or in that branch (AUTZ-04);
   * {@code detail} names the permission.
   */
  PERMISSION_DENIED("AUTH-003", HttpStatus.FORBIDDEN),

  /**
   * Sign-in with an e-mail or password that doesn't match (AUTN-07): the same answer for both, so
   * it doesn't tell which e-mails have an account.
   */
  WRONG_CREDENTIALS("AUTH-002", HttpStatus.UNAUTHORIZED),

  /**
   * The account uses two-step sign-in and the request has no valid code for it (AUTN-07, AUTN-08).
   */
  TWO_STEP_NEEDED("AUTH-004", HttpStatus.UNAUTHORIZED),

  /** Turning two-step sign-in on with a code that isn't right for the new secret (AUTN-08). */
  WRONG_TWO_STEP_CODE("AUTH-005", HttpStatus.BAD_REQUEST),

  /** Setting up two-step sign-in when it is already on (AUTN-08). */
  TWO_STEP_ALREADY_ON("AUTH-006", HttpStatus.CONFLICT),

  /**
   * A token that only sets up two-step sign-in, used for anything else: the person's role requires
   * two-step sign-in and they haven't set it up yet (AUTN-08).
   */
  TWO_STEP_SETUP_REQUIRED("AUTH-007", HttpStatus.FORBIDDEN),

  /**
   * A request that uses the refresh cookie from somewhere other than the admin web app: no {@code
   * Origin}, or another one (AUTN-10).
   */
  CROSS_SITE_REFUSED("AUTH-008", HttpStatus.FORBIDDEN),

  /**
   * An e-mailed link (password reset, invitation) that is unknown, already used, replaced by a
   * newer one, or expired (AUTN-14, AUTN-15).
   */
  LINK_INVALID("AUTH-009", HttpStatus.BAD_REQUEST),

  /** A staff PIN that doesn't match, or someone without one (AUTN-16). */
  WRONG_PIN("AUTH-010", HttpStatus.UNAUTHORIZED),

  /** A built-in role is changed: they are copied, never edited (AUTZ-02, dd:role). */
  ROLE_BUILT_IN("AUTH-011", HttpStatus.CONFLICT),

  /**
   * A change would leave the shop with nobody who manages users in every branch, and so nobody who
   * could put it right (AUTZ-03).
   */
  LAST_USER_MANAGER("AUTH-012", HttpStatus.CONFLICT),

  /**
   * A register's own token, with no one signed in on it, where a person must be (DEVC-04): it is
   * accepted only where a register works alone, PIN sign-in and sync.
   */
  PERSON_REQUIRED("AUTH-013", HttpStatus.FORBIDDEN),

  /**
   * Signing in with a PIN on a register of a branch where the person holds no role (DEVC-04): one
   * for that branch or for every branch is needed.
   */
  NOT_AT_THIS_BRANCH("AUTH-014", HttpStatus.FORBIDDEN),

  /**
   * A new shop's owner signing in before confirming their e-mail address (BIZ-01): the password was
   * right, so a new link is sent, at most one a minute.
   */
  EMAIL_UNCONFIRMED("AUTH-015", HttpStatus.FORBIDDEN),

  /**
   * Changing one's password (ADMA-11) with a current password that isn't right. It counts as a
   * failed sign-in of the account, so guessing it meets the same lockout.
   */
  WRONG_CURRENT_PASSWORD("AUTH-016", HttpStatus.BAD_REQUEST);

  private final String code;
  private final HttpStatus status;

  IamError(String code, HttpStatus status) {
    this.code = code;
    this.status = status;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public HttpStatus status() {
    return status;
  }
}
