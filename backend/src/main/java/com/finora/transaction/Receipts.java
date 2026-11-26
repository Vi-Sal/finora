package com.finora.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finora.common.Db;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class Receipts {
  private static final int MAX = 5 * 1024 * 1024;
  private final Db db;
  private final String base, key, bucket;
  private final ObjectMapper json;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

  public Receipts(
      Db db,
      ObjectMapper json,
      @Value("${SUPABASE_URL:}") String base,
      @Value("${SUPABASE_STORAGE_SERVICE_KEY:}") String key,
      @Value("${SUPABASE_RECEIPTS_BUCKET:}") String bucket) {
    this.db = db;
    this.json = json;
    this.base = base.replaceAll("/+$", "");
    this.key = key;
    this.bucket = bucket;
    if (!base.isBlank() && !base.startsWith("https://"))
      throw new IllegalStateException("Storage requires HTTPS");
  }

  private boolean enabled() {
    return !base.isEmpty() && !key.isBlank() && bucket.matches("[a-zA-Z0-9_-]+");
  }

  @GetMapping("/receipts/config")
  public Map<String, Object> config() {
    return Map.of("enabled", enabled(), "max_bytes", MAX);
  }

  @GetMapping("/transactions/{id}/receipts")
  public List<Map<String, Object>> list(@PathVariable UUID id) {
    return db.rows(
        "select id,media_type,byte_size,created_at from transaction_attachments where user_id=:u"
            + " and transaction_id=:id order by created_at",
        "u",
        db.user(),
        "id",
        id);
  }

  private HttpResponse<byte[]> request(String path, String method, String type, byte[] body) {
    if (!enabled())
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE, "Private receipt storage is unavailable");
    var b =
        HttpRequest.newBuilder(URI.create(base + "/storage/v1/" + path))
            .timeout(Duration.ofSeconds(20))
            .header("apikey", key)
            .header("Authorization", "Bearer " + key);
    if (type != null) b.header("Content-Type", type);
    try {
      var r =
          client.send(
              b.method(
                      method,
                      body == null
                          ? HttpRequest.BodyPublishers.noBody()
                          : HttpRequest.BodyPublishers.ofByteArray(body))
                  .build(),
              HttpResponse.BodyHandlers.ofByteArray());
      if (r.statusCode() / 100 != 2
          && !(method.equals("DELETE")
              && (r.statusCode() == 404
                  || (r.statusCode() == 400
                      && json.readTree(r.body()).path("error").asText().equals("not_found")))))
        throw new IOException();
      return r;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw unavailable();
    } catch (IOException ex) {
      throw unavailable();
    }
  }

  private ResponseStatusException unavailable() {
    return new ResponseStatusException(
        HttpStatus.BAD_GATEWAY, "Private receipt storage could not complete the request");
  }

  static String detect(byte[] b) {
    String header = new String(b, 0, Math.min(16, b.length), StandardCharsets.ISO_8859_1);
    if (header.startsWith("%PDF-")
        && new String(
                b,
                Math.max(0, b.length - 1024),
                Math.min(1024, b.length),
                StandardCharsets.ISO_8859_1)
            .contains("%%EOF")) return "application/pdf";
    if (b.length > 12
        && b[0] == (byte) 0xff
        && b[1] == (byte) 0xd8
        && b[2] == (byte) 0xff
        && b[b.length - 2] == (byte) 0xff
        && b[b.length - 1] == (byte) 0xd9) return "image/jpeg";
    if (b.length > 32 && header.startsWith("\u0089PNG\r\n\u001a\n") && header.endsWith("IHDR"))
      return "image/png";
    if (b.length > 16 && header.startsWith("RIFF") && header.substring(8).startsWith("WEBPVP8"))
      return "image/webp";
    throw new ResponseStatusException(
        HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Choose a JPEG, PNG, WebP or PDF receipt");
  }

  @PostMapping("/transactions/{id}/receipts")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public Map<String, UUID> upload(@PathVariable UUID id, @RequestParam("file") MultipartFile file)
      throws IOException {
    UUID u = db.user();
    db.lock(u);
    db.row("select id from transactions where user_id=:u and id=:id", "u", u, "id", id);
    Db.require(file.getSize() > 0 && file.getSize() <= MAX, "Receipts must be under 5 MiB");
    var bytes = file.getBytes();
    String type = detect(bytes);
    Db.require(type.equals(file.getContentType()), "File contents do not match the selected type");
    var visibility =
        json.readTree(request("bucket/" + bucket, "GET", null, null).body()).path("public");
    if (!visibility.isBoolean() || visibility.booleanValue())
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Configure a private storage bucket");
    UUID attachment = UUID.randomUUID();
    String path = u + "/" + id + "/" + attachment;
    db.run(
        "insert into"
            + " transaction_attachments(id,user_id,transaction_id,storage_key,media_type,byte_size)"
            + " values(:a,:u,:id,:k,:t,:s)",
        "a",
        attachment,
        "u",
        u,
        "id",
        id,
        "k",
        path,
        "t",
        type,
        "s",
        bytes.length);
    request("object/" + bucket + "/" + path, "POST", type, bytes);
    return Map.of("id", attachment);
  }

  @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 60000, initialDelay = 10000)
  public void removeDeletedReceipts() {
    if (!enabled()) return;
    for (var row :
        db.rows("select id,storage_key from receipt_deletions order by created_at limit 100")) {
      try {
        request("object/" + bucket + "/" + row.get("storage_key"), "DELETE", null, null);
        db.run("delete from receipt_deletions where id=:id", "id", row.get("id"));
      } catch (ResponseStatusException ex) {
        return;
      }
    }
  }

  @GetMapping("/receipts/{id}")
  public ResponseEntity<byte[]> download(@PathVariable UUID id) {
    var r =
        db.row(
            "select storage_key,media_type from transaction_attachments where user_id=:u and"
                + " id=:id",
            "u",
            db.user(),
            "id",
            id);
    String type = (String) r.get("media_type");
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(type))
        .header("Cache-Control", "no-store")
        .header("Content-Disposition", "attachment; filename=receipt." + type.split("/")[1])
        .body(
            request(
                    "object/authenticated/" + bucket + "/" + r.get("storage_key"),
                    "GET",
                    null,
                    null)
                .body());
  }
}
