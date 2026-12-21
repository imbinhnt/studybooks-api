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
import studybooks.listing.dto.ListingDtos.ListingCardView;
import studybooks.listing.dto.ListingDtos.ListingDetailView;
import studybooks.listing.dto.ListingDtos.SellerProfileView;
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

    public PublicListingService(ListingRepository listings,
                                ListingConditionItemRepository conditionItems,
                                ListingCourseRepository listingCourses,
                                UserRepository users, JdbcClient jdbc) {
        this.listings = listings;
        this.conditionItems = conditionItems;
        this.listingCourses = listingCourses;
        this.users = users;
        this.jdbc = jdbc;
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
                listing.getCreatedAt().toString());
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
        List<ListingCardView> cards = available.stream().map(l -> new ListingCardView(
                l.getId(), l.getType(), l.getTitle(), l.getAuthor(), l.getPriceVnd(),
                l.getConditionGrade(), l.getOriginality(),
                codes.getOrDefault(l.getId(), List.of()), l.getCreatedAt().toString())).toList();
        return new SellerProfileView(sellerSummary(seller), cards);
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
                count > 0 ? average : null, count);
    }

    private CourseSummary courseSummary(Course course) {
        var university = course.getFaculty() != null ? course.getFaculty().getUniversity() : null;
        return new CourseSummary(course.getCode(), course.getName(), course.getTypicalSemester(),
                university != null ? university.getCode() : null,
                university != null ? university.getName() : null);
    }
}
