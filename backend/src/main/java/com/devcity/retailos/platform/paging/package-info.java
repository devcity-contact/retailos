/**
 * Lists (CORE-06): cursor paging ({@code ?limit=50&cursor=…} returns {@code nextCursor}), sorting
 * from an explicit allowlist ({@code ?sort=-completedAt}) and the shared date filter ({@code
 * ?from=…&to=…}). Keyset paging only: offset paging isn't allowed on large tables
 * (../Doc/api.html#conventions). See {@link com.devcity.retailos.platform.paging.Sorting}.
 */
package com.devcity.retailos.platform.paging;
