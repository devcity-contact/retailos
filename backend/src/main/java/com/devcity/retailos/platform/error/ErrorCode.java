package com.devcity.retailos.platform.error;

import org.springframework.http.HttpStatus;

/**
 * A stable error code from the catalog (../Doc/modules.html#errors), such as {@code AUTH-003}, with
 * its HTTP status. Each module lists its own codes in an enum that implements this; {@link
 * CommonError} has the ones every module shares.
 *
 * <p>The text is in the message bundles: {@code error.<CODE>.title}, and optionally {@code
 * error.<CODE>.detail} with {@code {0}}, {@code {1}}… for the {@link DomainException}'s arguments.
 * {@code ErrorCatalogTest} checks that every code has its title.
 */
public interface ErrorCode {

  /** The code clients and logs use, e.g. {@code AUTH-003}. Never changes once released. */
  String code();

  HttpStatus status();
}
