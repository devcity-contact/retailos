/**
 * Devices module.
 *
 * <p>Register enrollment, heartbeat, remote lock.
 *
 * <p>Owns tables: {@code device}, {@code device_enrollment}, {@code device_heartbeat}.
 *
 * <p>Other modules use it only through {@code DevicesApi} in this package (INV-08). Everything
 * under {@code internal} is private.
 */
@ApplicationModule(displayName = "Devices")
package com.devcity.retailos.devices;

import org.springframework.modulith.ApplicationModule;
