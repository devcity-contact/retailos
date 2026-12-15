/**
 * Identity & access module.
 *
 * <p>Login, 2-step sign-in, staff PIN, permissions.
 *
 * <p>Owns tables: {@code app_user}, {@code role}, {@code role_permission}, {@code role_limit},
 * {@code user_role}, {@code refresh_token}.
 *
 * <p>Other modules use it only through {@code IamApi} in this package (INV-08). Everything under
 * {@code internal} is private.
 */
@ApplicationModule(displayName = "Identity & access")
package com.devcity.retailos.iam;

import org.springframework.modulith.ApplicationModule;
