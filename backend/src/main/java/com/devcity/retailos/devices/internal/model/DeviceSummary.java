package com.devcity.retailos.devices.internal.model;

import java.util.List;
import java.util.UUID;

/**
 * A device as the device list shows it (DEVC-08, screen A-83).
 *
 * @param registerCode its branch's code and its register's, e.g. CMB01-R02, as on its receipts
 * @param registerName what the shop calls the register; null if unnamed
 * @param online in touch within the last 5 minutes
 * @param attention why it needs help; empty if it doesn't
 */
public record DeviceSummary(
    DeviceRow device,
    String registerCode,
    String registerName,
    UUID branchId,
    boolean online,
    List<Attention> attention) {

  public DeviceSummary {
    attention = List.copyOf(attention);
  }
}
