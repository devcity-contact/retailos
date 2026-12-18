/**
 * Log lines (CORE-09, ../Doc/operations.html#logging): one JSON object per line on stdout, with the
 * request's fields from {@link com.devcity.retailos.platform.web.LogFields}, and phone numbers,
 * e-mails, tokens and PINs masked ({@link com.devcity.retailos.platform.logging.LogMasking}). Error
 * reports to Sentry or GlitchTip are cleaned the same way ({@link
 * com.devcity.retailos.platform.logging.ErrorReports}, OBS-01).
 */
package com.devcity.retailos.platform.logging;
