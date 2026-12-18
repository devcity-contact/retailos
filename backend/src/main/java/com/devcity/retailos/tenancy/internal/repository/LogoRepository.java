package com.devcity.retailos.tenancy.internal.repository;

import com.devcity.retailos.tenancy.internal.model.StoredLogo;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The current shop's logo (BIZ-03, dd:tenant_logo): one row, replaced by each upload. Each query
 * names the shop the transaction is set to as well as relying on row-level security (TNT-02).
 */
@Repository
public class LogoRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public LogoRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The current shop's logo, with its bytes; empty if it has none. */
  public Optional<StoredLogo> logo() {
    return jdbc.sql(
            "select content_type, content, size_bytes, sha256 from tenant_logo where tenant_id = "
                + CURRENT_SHOP)
        .query((row, n) ->
            new StoredLogo(
                row.getString("content_type"),
                row.getBytes("content"),
                row.getInt("size_bytes"),
                row.getString("sha256")))
        .optional();
  }

  /** The current shop's logo without its bytes, for its address; empty if it has none. */
  public Optional<StoredLogo> details() {
    return jdbc.sql(
            "select content_type, size_bytes, sha256 from tenant_logo where tenant_id = "
                + CURRENT_SHOP)
        .query((row, n) ->
            new StoredLogo(
                row.getString("content_type"),
                null,
                row.getInt("size_bytes"),
                row.getString("sha256")))
        .optional();
  }

  /** Stores the current shop's logo, replacing the one it had. */
  public void save(String contentType, byte[] content, String sha256, UUID by) {
    jdbc.sql(
            """
            insert into tenant_logo (tenant_id, content_type, content, size_bytes, sha256,
                   created_by)
            values (%s, :type, :content, :size, :sha, :by)
            on conflict (tenant_id) do update
               set content_type = excluded.content_type, content = excluded.content,
                   size_bytes = excluded.size_bytes, sha256 = excluded.sha256,
                   version = tenant_logo.version + 1, updated_at = now(), updated_by = :by
            """
                .formatted(CURRENT_SHOP))
        .param("type", contentType)
        .param("content", content)
        .param("size", content.length)
        .param("sha", sha256)
        .param("by", by)
        .update();
  }
}
