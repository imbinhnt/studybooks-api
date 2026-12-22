package studybooks.listing;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.auth.User;
import studybooks.auth.UserRepository;
import studybooks.catalog.entity.Course;
import studybooks.common.ApiException;
import studybooks.listing.dto.ListingDtos.ConditionItem;
import studybooks.listing.dto.ListingDtos.CourseSummary;
import studybooks.listing.dto.ListingDtos.ImageView;
import studybooks.listing.dto.ListingDtos.ListingCardView;
import studybooks.listing.dto.ListingDtos.ReviewView;
import studybooks.listing.dto.ListingDtos.ListingDetailView;
import studybooks.listing.dto.ListingDtos.SellerProfileView;
import studybooks.listing.dto.ListingDtos.TrustStats;
import studybooks.listing.dto.ListingDtos.SellerSummary;

/**
 * Trang công khai của tin và người bán. Không bao giờ trả email hay thông tin
 * liên hệ; liên hệ chỉ mở theo giao dịch đã duyệt.
 */
@Service
public class PublicListingService {

    private final ListingRepository listings;
    private final ListingConditionItemRepository conditionItems;
    private final ListingCourseRepository listingCourses;
    private final UserRepository users;
    private final JdbcClient jdbc;
    private final HonorService honor;

    public PublicListingService(ListingRepository listings,
                                ListingConditionItemRepository conditionItems,
                                ListingCourseRepository listingCourses,
                                UserRepository users, JdbcClient jdbc, HonorService honor) {
        this.listings = listings;
        this.conditionItems = conditionItems;
        this.listingCourses = listingCourses;
        this.users = users;
        this.jdbc = jdbc;
        this.honor = honor;
    }

    @Transactional(readOnly = true)
    public ListingDetailView detail(Long id) {
        Listing listing = listings.findById(id)
                .filter(l -> "AVAILABLE".equals(l.getStatus()) || "IN_TRANSACTION".equals(l.getStatus()) || "COMPLETED".equals(l.getStatus()))
                .filter(l -> !"AVAILABLE".equals(l.getStatus()) || l.getExpiresAt().isAfter(java.time.Instant.now()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND",
                        "Tin không tồn tại hoặc đã bị ẩn"));
        List<CourseSummary> courses = listingCourses.findByListingIn(List.of(listing)).stream()
                .map(lc -> courseSummary(lc.getCourse())).toList();
        List<ConditionItem> items = conditionItems.findByListingIn(List.of(listing)).stream()
                .map(i -> new ConditionItem(i.getItemCode(), i.getValueCode())).toList();
        return new ListingDetailView(listing.getId(), listing.getType(), listing.getTitle(),
                listing.getAuthor(), listing.getIsbn(), listing.getPriceVnd(),
                listing.getConditionGrade(), listing.getOriginality(), listing.isAcceptCash(),
                listing.isAcceptTransfer(), listing.getCampusArea(), listing.getNote(),
                listing.getStatus(), courses, items, sellerSummary(listing.getSeller()),
                listing.getCreatedAt().toString(), imagesOf(listing.getId()),
                reviewsOf(listing.getSeller().getId()));
    }

    @Transactional(readOnly = true)
    public SellerProfileView sellerProfile(Long userId) {
        User seller = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND",
                        "Không tìm thấy người bán"));
        List<Listing> available = listings.findBySellerOrderByCreatedAtDesc(seller).stream()
                .filter(l -> "AVAILABLE".equals(l.getStatus()) && l.getExpiresAt().isAfter(java.time.Instant.now())).toList();
        Map<Long, List<String>> codes = new java.util.HashMap<>();
        for (ListingCourse lc : listingCourses.findByListingIn(available)) {
            codes.computeIfAbsent(lc.getListing().getId(), k -> new java.util.ArrayList<>())
                    .add(lc.getCourse().getCode());
        }
        List<ListingCardView> cards = available.stream().map(l -> {
            List<ImageView> images = imagesOf(l.getId());
            ImageView cover = images.isEmpty() ? null : images.get(0);
            return new ListingCardView(
                    l.getId(), l.getType(), l.getTitle(), l.getAuthor(), l.getPriceVnd(),
                    l.getConditionGrade(), l.getOriginality(),
                    codes.getOrDefault(l.getId(), List.of()), l.getCreatedAt().toString(),
                    cover == null ? null : cover.url(), cover != null && cover.illustration());
        }).toList();
        return new SellerProfileView(sellerSummary(seller), cards, reviewsPage(seller.getId(), 0, 10), trustStats(seller));
    }

    private List<ImageView> imagesOf(Long listingId) {
        return jdbc.sql("SELECT id, path, sort_order, is_illustration FROM listing_images "
                        + "WHERE listing_id = ? ORDER BY sort_order, id")
                .param(listingId)
                .query((rs, row) -> new ImageView(rs.getLong(1),
                        "/api/v1/images/listings/" + rs.getString(2), rs.getInt(3), rs.getBoolean(4)))
                .list();
    }

    private List<ReviewView> reviewsOf(Long userId) {
        return reviewsPage(userId, 0, 10);
    }

    /** Danh gia nguoi nay nhan duoc, moi nhat truoc, kem anh, sach, loai giao dich va vai tro. */
    public List<ReviewView> reviewsPage(Long userId, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(50, Math.max(1, size));
        return jdbc.sql("SELECT r.id, r.stars, r.comment, u.display_name, r.created_at, "
                        + "l.title, l.type, CASE WHEN o.seller_id = ? THEN 'SELLER' ELSE 'BUYER' END "
                        + "FROM ratings r JOIN users u ON u.id = r.rater_id "
                        + "JOIN orders o ON o.id = r.order_id JOIN listings l ON l.id = o.listing_id "
                        + "WHERE r.ratee_id = ? AND r.hidden_at IS NULL "
                        + "ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?")
                .params(userId, userId, safeSize, safePage * safeSize)
                .query((rs, row) -> new ReviewView(rs.getLong(1), rs.getInt(2), rs.getString(3),
                        shortName(rs.getString(4)), rs.getTimestamp(5).toInstant().toString(),
                        jdbc.sql("SELECT path FROM rating_images WHERE rating_id = ? "
                                        + "ORDER BY sort_order, id")
                                .param(rs.getLong(1)).query(String.class).list().stream()
                                .map(path -> "/api/v1/images/reviews/" + path).toList(),
                        rs.getString(6), rs.getString(7), rs.getString(8)))
                .list();
    }

    public long reviewsTotal(Long userId) {
        Long total = jdbc.sql("SELECT COUNT(*) FROM ratings WHERE ratee_id = ? AND hidden_at IS NULL")
                .param(userId).query(Long.class).single();
        return total == null ? 0 : total;
    }

    private static String shortName(String name) {
        if (name == null || name.isBlank()) return "Sinh viên";
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 1) return parts[0];
        return parts[parts.length - 2].charAt(0) + ". " + parts[parts.length - 1];
    }

    /**
     * Chi so niem tin tu du lieu that. Ti le hoan tat = don COMPLETED / don da duoc duyet
     * (da roi REQUESTED/SUSPENDED/REJECTED) ma nguoi nay tham gia o ca hai vai; chua co don
     * da duyet thi ti le null, khong bia so. Khong hien thoi gian phan hoi vi chua co du lieu
     * dang tin cay.
     */
    private TrustStats trustStats(User seller) {
        Long id = seller.getId();
        Map<String, Object> orders = jdbc.sql(
                        "SELECT COUNT(*) FILTER (WHERE status = 'COMPLETED') AS completed, "
                                + "COUNT(*) FILTER (WHERE status NOT IN ('REQUESTED','SUSPENDED','REJECTED')) AS accepted "
                                + "FROM orders WHERE buyer_id = ? OR seller_id = ?")
                .params(id, id).query().singleRow();
        long completed = ((Number) orders.get("completed")).longValue();
        long accepted = ((Number) orders.get("accepted")).longValue();
        Map<String, Object> active = jdbc.sql(
                        "SELECT COUNT(*) FILTER (WHERE type = 'SELL') AS sell, "
                                + "COUNT(*) FILTER (WHERE type = 'EXCHANGE') AS exchange, "
                                + "COUNT(*) FILTER (WHERE type = 'GIFT') AS gift "
                                + "FROM listings WHERE seller_id = ? AND status = 'AVAILABLE' AND expires_at > now()")
                .param(id).query().singleRow();
        java.util.Map<Integer, Long> distribution = new java.util.TreeMap<>(
                java.util.Comparator.reverseOrder());
        for (int stars = 5; stars >= 1; stars--) distribution.put(stars, 0L);
        jdbc.sql("SELECT stars, COUNT(*) AS cnt FROM ratings "
                        + "WHERE ratee_id = ? AND hidden_at IS NULL GROUP BY stars")
                .param(id)
                .query((rs, row) -> distribution.put(rs.getInt(1), rs.getLong(2)))
                .list();
        java.sql.Timestamp joined = jdbc.sql("SELECT created_at FROM users WHERE id = ?")
                .param(id).query(java.sql.Timestamp.class).single();
        return new TrustStats(
                joined == null ? null : joined.toInstant().toString(),
                completed, accepted,
                accepted > 0 ? (double) completed / accepted : null,
                ((Number) active.get("sell")).longValue(),
                ((Number) active.get("exchange")).longValue(),
                ((Number) active.get("gift")).longValue(),
                distribution, reviewsTotal(id));
    }

    private SellerSummary sellerSummary(User seller) {
        Map<String, Object> rating = jdbc.sql(
                        "SELECT AVG(stars)::float8 AS avg, COUNT(*) AS cnt FROM ratings "
                                + "WHERE ratee_id = ? AND hidden_at IS NULL")
                .param(seller.getId()).query().singleRow();
        Double average = (Double) rating.get("avg");
        long count = ((Number) rating.get("cnt")).longValue();
        return new SellerSummary(seller.getId(), seller.getDisplayName(),
                seller.getUniversity() != null ? seller.getUniversity().getCode() : null,
                seller.getUniversity() != null ? seller.getUniversity().getName() : null,
                count > 0 ? average : null, count, honor.isTrusted(seller.getId()));
    }

    private CourseSummary courseSummary(Course course) {
        var university = course.getFaculty() != null ? course.getFaculty().getUniversity() : null;
        return new CourseSummary(course.getCode(), course.getName(), course.getTypicalSemester(),
                university != null ? university.getCode() : null,
                university != null ? university.getName() : null);
    }
}
