package com.devcity.retailos.devices.internal.model;

/** Why a device needs someone to look at it (DEVC-08, the "needs help" filter of screen A-83). */
public enum Attention {
  /** A manager locked it (DEVC-06). */
  LOCKED,
  /** No contact for over a day. */
  OFFLINE_OVER_A_DAY,
  /** Offline with sales still waiting on it to be sent. */
  SALES_WAITING_OFFLINE,
  /** Outbox items it stopped retrying: support has to look. */
  BLOCKED_ITEMS,
  /** Its app is older than the server supports (DEVC-05): it must update. */
  BELOW_MINIMUM_VERSION,
  /** Its clock is more than 5 minutes off the server's. */
  CLOCK_OFF
}
