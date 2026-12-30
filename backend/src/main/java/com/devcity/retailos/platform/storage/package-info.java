/**
 * File storage (CATL-07, ../Doc/security.html#tenant-isolation): the {@link
 * com.devcity.retailos.platform.storage.FileStorage} port, over any S3-compatible service, so the
 * provider can change without the code that stores.
 *
 * <ul>
 *   <li>Every key is the current shop's: callers give a key such as {@code
 *       products/0190…/image.jpg}, and it is stored under {@code tenants/{tenantId}/}. A key can't
 *       climb out of it ({@code ..}), so one shop never names another's files (INV-01).
 *   <li>Files are read by the browser or the register through a signed link that lasts 5 minutes
 *       ({@link com.devcity.retailos.platform.storage.FileStorage#link}). Ask for one only after
 *       checking the caller's permission: an endpoint with {@code @PreAuthorize}, which then
 *       redirects or returns the link. The bucket itself is never public.
 *   <li>Settings: {@code S3_BUCKET}, {@code S3_ENDPOINT} (empty for AWS), {@code
 *       S3_PUBLIC_ENDPOINT} (the address in signed links, when browsers reach the service by
 *       another name than the backend does), {@code S3_REGION}, {@code S3_ACCESS_KEY} and {@code
 *       S3_SECRET_KEY}, a secret. Locally, SeaweedFS in docker compose; required on staging and in
 *       production. Without a bucket, as in tests, storage refuses every call.
 *   <li>The {@code storage} health check asks for the bucket and is part of readiness (CORE-14): an
 *       instance that can't reach its storage gets no traffic, and isn't restarted for it.
 *   <li>Never log a key's file name or a link: a link opens the file to whoever has it.
 * </ul>
 */
package com.devcity.retailos.platform.storage;
