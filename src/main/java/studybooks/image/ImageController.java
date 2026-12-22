package studybooks.image;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import studybooks.common.ApiException;
import studybooks.image.ImageStorageService.StoredImage;

/**
 * Anh ba khau: dang tin (toi da 5), xac nhan ban giao (toi da 3 moi phia,
 * chi hai phia don va quan tri xem), danh gia (toi da 3).
 */
@RestController
@RequestMapping("/api/v1")
public class ImageController {

    public record ImageView(long id, String url, int sortOrder, boolean illustration) {}
    public record HandoverImageView(long id, String side, long uploadedBy, String createdAt) {}
    public record ReorderRequest(List<Long> imageIds) {}

    private final JdbcClient jdbc;
    private final ImageStorageService storage;

    public ImageController(JdbcClient jdbc, ImageStorageService storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    // ---------- Anh dang tin ----------

    @PostMapping(value = "/me/listings/{id}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadListingImages(@AuthenticationPrincipal Long userId,
                                                   @PathVariable long id,
                                                   @RequestParam("files") List<MultipartFile> files,
                                                   @RequestParam(value = "illustration", defaultValue = "false")
                                                   boolean illustration) {
        requireListingOwner(userId, id);
        long existing = count("SELECT COUNT(*) FROM listing_images WHERE listing_id = ?", id);
        if (existing + files.size() > 5) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MANY_IMAGES",
                    "Mỗi tin tối đa 5 ảnh");
        }
        int next = (int) existing;
        for (MultipartFile file : files) {
            StoredImage stored = storage.store("listings", file);
            jdbc.sql("INSERT INTO listing_images(listing_id, path, sort_order, file_size, "
                            + "content_type, uploaded_by, is_illustration) VALUES (?,?,?,?,?,?,?)")
                    .params(id, stored.filename(), next++, stored.fileSize(), stored.contentType(),
                            userId, illustration)
                    .update();
        }
        return Map.of("data", listingImages(id));
    }

    @DeleteMapping("/me/listings/{id}/images/{imageId}")
    public Map<String, Object> deleteListingImage(@AuthenticationPrincipal Long userId,
                                                  @PathVariable long id, @PathVariable long imageId) {
        requireListingOwner(userId, id);
        String path = jdbc.sql("SELECT path FROM listing_images WHERE id = ? AND listing_id = ?")
                .params(imageId, id).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND",
                        "Không tìm thấy ảnh"));
        jdbc.sql("DELETE FROM listing_images WHERE id = ?").param(imageId).update();
        storage.delete("listings", path);
        return Map.of("data", listingImages(id));
    }

    @PutMapping("/me/listings/{id}/images/order")
    public Map<String, Object> reorderListingImages(@AuthenticationPrincipal Long userId,
                                                    @PathVariable long id,
                                                    @RequestBody ReorderRequest request) {
        requireListingOwner(userId, id);
        List<Long> current = jdbc.sql("SELECT id FROM listing_images WHERE listing_id = ?")
                .param(id).query(Long.class).list();
        if (request == null || request.imageIds() == null
                || request.imageIds().size() != current.size()
                || !current.containsAll(request.imageIds())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_ORDER",
                    "Thứ tự ảnh phải gồm đúng các ảnh hiện có của tin");
        }
        for (int i = 0; i < request.imageIds().size(); i++) {
            jdbc.sql("UPDATE listing_images SET sort_order = ? WHERE id = ? AND listing_id = ?")
                    .params(i, request.imageIds().get(i), id).update();
        }
        return Map.of("data", listingImages(id));
    }

    public List<ImageView> listingImages(long listingId) {
        return jdbc.sql("SELECT id, path, sort_order, is_illustration FROM listing_images "
                        + "WHERE listing_id = ? ORDER BY sort_order, id")
                .param(listingId)
                .query((rs, row) -> new ImageView(rs.getLong(1),
                        "/api/v1/images/listings/" + rs.getString(2), rs.getInt(3), rs.getBoolean(4)))
                .list();
    }

    // ---------- Anh xac nhan ban giao ----------

    @PostMapping(value = "/orders/{id}/handover-images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadHandoverImages(@AuthenticationPrincipal Long userId,
                                                    @PathVariable long id,
                                                    @RequestParam("files") List<MultipartFile> files) {
        Map<String, Object> order = requireOrder(id);
        String side = sideOf(userId, order);
        if (!"AWAITING_HANDOVER".equals(order.get("status"))) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_AWAITING_HANDOVER",
                    "Đơn chưa tới bước giao nhận");
        }
        long existing = jdbc.sql("SELECT COUNT(*) FROM handover_images WHERE order_id = ? AND side = ?")
                .params(id, side).query(Long.class).single();
        if (existing + files.size() > 3) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MANY_IMAGES",
                    "Mỗi phía tối đa 3 ảnh bàn giao");
        }
        int next = (int) existing;
        for (MultipartFile file : files) {
            StoredImage stored = storage.store("handovers", file);
            jdbc.sql("INSERT INTO handover_images(order_id, side, path, sort_order, file_size, "
                            + "content_type, uploaded_by) VALUES (?,?,?,?,?,?,?)")
                    .params(id, side, stored.filename(), next++, stored.fileSize(),
                            stored.contentType(), userId)
                    .update();
        }
        return Map.of("data", handoverImageViews(id));
    }

    @GetMapping("/orders/{id}/handover-images")
    public Map<String, Object> listHandoverImages(@AuthenticationPrincipal Long userId,
                                                  @PathVariable long id) {
        requireOrderViewer(userId, id);
        return Map.of("data", handoverImageViews(id));
    }

    @GetMapping("/orders/{id}/handover-images/{imageId}/file")
    public ResponseEntity<Resource> handoverImageFile(@AuthenticationPrincipal Long userId,
                                                      @PathVariable long id, @PathVariable long imageId) {
        requireOrderViewer(userId, id);
        Map<String, Object> row = jdbc.sql(
                        "SELECT path, content_type FROM handover_images WHERE id = ? AND order_id = ?")
                .params(imageId, id).query((rs, rowNum) -> java.util.Map.<String, Object>of("path", rs.getString(1), "content_type", rs.getString(2))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND",
                        "Không tìm thấy ảnh"));
        return serve(storage.resolve("handovers", (String) row.get("path")),
                (String) row.get("content_type"));
    }

    private List<HandoverImageView> handoverImageViews(long orderId) {
        return jdbc.sql("SELECT id, side, uploaded_by, created_at FROM handover_images "
                        + "WHERE order_id = ? ORDER BY side, sort_order, id")
                .param(orderId)
                .query((rs, row) -> new HandoverImageView(rs.getLong(1), rs.getString(2),
                        rs.getLong(3), rs.getTimestamp(4).toInstant().toString()))
                .list();
    }

    // ---------- Anh danh gia ----------

    @PostMapping(value = "/orders/{id}/rating/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadRatingImages(@AuthenticationPrincipal Long userId,
                                                  @PathVariable long id,
                                                  @RequestParam("files") List<MultipartFile> files) {
        Long ratingId = jdbc.sql("SELECT id FROM ratings WHERE order_id = ? AND rater_id = ?")
                .params(id, userId).query(Long.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "RATING_NOT_FOUND",
                        "Hãy gửi đánh giá trước khi đính ảnh"));
        long existing = count("SELECT COUNT(*) FROM rating_images WHERE rating_id = ?", ratingId);
        if (existing + files.size() > 3) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MANY_IMAGES",
                    "Mỗi đánh giá tối đa 3 ảnh");
        }
        int next = (int) existing;
        for (MultipartFile file : files) {
            StoredImage stored = storage.store("reviews", file);
            jdbc.sql("INSERT INTO rating_images(rating_id, path, sort_order, file_size, "
                            + "content_type, uploaded_by) VALUES (?,?,?,?,?,?)")
                    .params(ratingId, stored.filename(), next++, stored.fileSize(),
                            stored.contentType(), userId)
                    .update();
        }
        return Map.of("data", ratingImageUrls(ratingId));
    }

    public List<String> ratingImageUrls(long ratingId) {
        return jdbc.sql("SELECT path FROM rating_images WHERE rating_id = ? ORDER BY sort_order, id")
                .param(ratingId).query(String.class).list().stream()
                .map(path -> "/api/v1/images/reviews/" + path).toList();
    }

    // ---------- Phuc vu file cong khai (anh tin va anh danh gia) ----------

    @GetMapping("/images/listings/{filename}")
    public ResponseEntity<Resource> listingImageFile(@PathVariable String filename) {
        return servePublic("listings", filename);
    }

    @GetMapping("/images/reviews/{filename}")
    public ResponseEntity<Resource> reviewImageFile(@PathVariable String filename) {
        return servePublic("reviews", filename);
    }

    private ResponseEntity<Resource> servePublic(String kind, String filename) {
        Path path = storage.resolve(kind, filename);
        if (!Files.exists(path)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Không tìm thấy ảnh");
        }
        return serve(path, filename.endsWith(".png") ? "image/png" : "image/jpeg");
    }

    private ResponseEntity<Resource> serve(Path path, String contentType) {
        if (!Files.exists(path)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Không tìm thấy ảnh");
        }
        try {
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(
                            contentType == null ? "image/jpeg" : contentType))
                    .contentLength(Files.size(path))
                    .body(new FileSystemResource(path));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "IMAGE_READ_FAILED",
                    "Không đọc được ảnh");
        }
    }

    // ---------- Kiem quyen ----------

    private void requireListingOwner(Long userId, long listingId) {
        Long sellerId = jdbc.sql("SELECT seller_id FROM listings WHERE id = ?")
                .param(listingId).query(Long.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND",
                        "Không tìm thấy tin"));
        if (!sellerId.equals(userId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_LISTING_OWNER",
                    "Chỉ chủ tin mới quản lý được ảnh của tin");
        }
    }

    private Map<String, Object> requireOrder(long orderId) {
        return jdbc.sql("SELECT buyer_id, seller_id, status FROM orders WHERE id = ?")
                .param(orderId).query((rs, rowNum) -> java.util.Map.<String, Object>of("buyer_id", rs.getLong(1), "seller_id", rs.getLong(2), "status", rs.getString(3))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Không tìm thấy đơn"));
    }

    private String sideOf(Long userId, Map<String, Object> order) {
        if (userId != null && userId.equals(((Number) order.get("buyer_id")).longValue())) {
            return "BUYER";
        }
        if (userId != null && userId.equals(((Number) order.get("seller_id")).longValue())) {
            return "SELLER";
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_PARTICIPANT",
                "Chỉ hai bên trong giao dịch mới đính được ảnh bàn giao");
    }

    private void requireOrderViewer(Long userId, long orderId) {
        Map<String, Object> order = requireOrder(orderId);
        boolean participant = userId != null
                && (userId.equals(((Number) order.get("buyer_id")).longValue())
                || userId.equals(((Number) order.get("seller_id")).longValue()));
        boolean admin = userId != null && jdbc.sql(
                        "SELECT COUNT(*) FROM users WHERE id = ? AND role = 'ADMIN'")
                .param(userId).query(Long.class).single() > 0;
        if (!participant && !admin) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_PARTICIPANT",
                    "Chỉ hai bên trong giao dịch và quản trị mới xem được ảnh bàn giao");
        }
    }

    private long count(String sql, long param) {
        return jdbc.sql(sql).param(param).query(Long.class).single();
    }
}
