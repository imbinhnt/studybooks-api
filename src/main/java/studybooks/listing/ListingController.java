package studybooks.listing;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import studybooks.auth.User;
import studybooks.auth.UserRepository;
import studybooks.catalog.entity.Book;
import studybooks.catalog.entity.Course;
import studybooks.catalog.repository.CourseBookRepository;
import studybooks.catalog.repository.CourseRepository;
import studybooks.common.ApiException;
import studybooks.listing.dto.ListingDtos.BookView;
import studybooks.listing.dto.ListingDtos.ConditionItem;
import studybooks.listing.dto.ListingDtos.ImageView;
import studybooks.listing.dto.ListingDtos.CreateListingRequest;
import studybooks.listing.dto.ListingDtos.ListingView;
import studybooks.listing.dto.ListingDtos.UpdateListingRequest;

@RestController
@RequestMapping("/api/v1")
public class ListingController {

    private final ListingService listingService;
    private final PublicListingService publicListings;
    private final HonorService honor;
    private final UserRepository users;
    private final CourseRepository courses;
    private final CourseBookRepository courseBooks;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;

    public ListingController(ListingService listingService, PublicListingService publicListings,
                             UserRepository users,
                             CourseRepository courses, CourseBookRepository courseBooks,
                             org.springframework.jdbc.core.simple.JdbcClient jdbc, HonorService honor) {
        this.listingService = listingService;
        this.publicListings = publicListings;
        this.users = users;
        this.courses = courses;
        this.courseBooks = courseBooks;
        this.jdbc = jdbc;
        this.honor = honor;
    }



    @PostMapping("/listings")
    public ResponseEntity<Map<String, Object>> create(Authentication authentication,
                                                      @Valid @RequestBody CreateListingRequest req) {
        User seller = currentUser(authentication);
        List<ConditionItem> items = req.conditionItems().stream()
                .map(i -> new ConditionItem(i.itemCode(), i.valueCode())).toList();
        Listing listing = listingService.create(seller, req, items);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("data", view(listing, items)));
    }

    @GetMapping("/listings/{id}")
    public Map<String, Object> listingDetail(@PathVariable Long id) {
        return Map.of("data", publicListings.detail(id));
    }

    @GetMapping("/users/{id}/profile")
    public Map<String, Object> sellerProfile(@PathVariable Long id) {
        return Map.of("data", publicListings.sellerProfile(id));
    }

    @GetMapping("/honor")
    public Map<String, Object> honor(@RequestParam(required = false) String faculty) {
        return Map.of("data", honor.board(faculty));
    }

    @GetMapping("/users/{id}/reviews")
    public Map<String, Object> sellerReviews(@PathVariable Long id,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "10") int size) {
        publicListings.sellerProfile(id);
        return Map.of("data", publicListings.reviewsPage(id, page, size),
                "meta", Map.of("total", publicListings.reviewsTotal(id),
                        "page", Math.max(0, page), "size", Math.min(50, Math.max(1, size))));
    }

    @PutMapping("/me/listings/{id}")
    public Map<String, Object> updateMyListing(Authentication authentication, @PathVariable Long id,
                                               @Valid @RequestBody UpdateListingRequest req) {
        List<ConditionItem> items = req.conditionItems().stream()
                .map(i -> new ConditionItem(i.itemCode(), i.valueCode())).toList();
        Listing listing = listingService.updateOwn(currentUser(authentication), id, req, items);
        return Map.of("data", view(listing, items));
    }

    @PostMapping("/me/listings/{id}/withdraw")
    public Map<String, Object> withdrawMyListing(Authentication authentication, @PathVariable Long id) {
        Listing listing = listingService.withdrawOwn(currentUser(authentication), id);
        return Map.of("data", view(listing,
                listingService.itemsByListing(List.of(listing)).getOrDefault(id, List.of())));
    }

    @PostMapping("/me/listings/{id}/renew")
    public Map<String, Object> renewMyListing(Authentication authentication, @PathVariable Long id) {
        Listing listing = listingService.renewOwn(currentUser(authentication), id);
        return Map.of("data", view(listing,
                listingService.itemsByListing(List.of(listing)).getOrDefault(id, List.of())));
    }

    @GetMapping("/me/listings")
    public Map<String, Object> myListings(Authentication authentication,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size,
                                          @RequestParam(required = false) String status) {
        List<Listing> mine = listingService.myListings(currentUser(authentication)).stream()
                .filter(l -> status == null || status.isBlank()
                        || ("EXPIRED".equals(status)
                            ? "AVAILABLE".equals(l.getStatus())
                                && l.getExpiresAt().isBefore(java.time.Instant.now())
                            : "AVAILABLE".equals(status)
                                ? "AVAILABLE".equals(l.getStatus())
                                    && !l.getExpiresAt().isBefore(java.time.Instant.now())
                                : status.equals(l.getStatus())))
                .toList();
        return Map.of("data", views(studybooks.common.Paging.slice(mine, page, size)),
                "meta", studybooks.common.Paging.meta(mine.size(), page, size));
    }

    @GetMapping("/courses/{code}/listings")
    public Map<String, Object> courseListings(@PathVariable String code) {
        return Map.of("data", views(listingService.listingsForCourse(code)));
    }

    @GetMapping("/courses/{code}/books")
    public Map<String, Object> courseBooks(@PathVariable String code) {
        List<Course> matches = courses.findAllByCode(code);
        if (matches.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy môn học");
        }
        if (matches.size() > 1) {
            throw new ApiException(HttpStatus.CONFLICT, "AMBIGUOUS_COURSE_CODE",
                    "Mã môn " + code + " có ở nhiều trường; hãy mở trang học phần kèm mã trường");
        }
        return Map.of("data", booksOf(matches.get(0)));
    }

    @GetMapping("/universities/{university}/courses/{code}/listings")
    public Map<String, Object> courseListings(@PathVariable String university, @PathVariable String code) {
        return Map.of("data", views(listingService.listingsForCourse(university, code)));
    }

    @GetMapping("/universities/{university}/courses/{code}/books")
    public Map<String, Object> courseBooks(@PathVariable String university, @PathVariable String code) {
        Course course = courses.findByUniversityAndCode(university, code)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND",
                        "Không tìm thấy học phần " + code + " tại trường " + university.toUpperCase()));
        return Map.of("data", booksOf(course));
    }

    private List<BookView> booksOf(Course course) {
        return courseBooks.findByCourse(course).stream().map(cb -> bookView(cb.getBook())).toList();
    }

    private User currentUser(Authentication authentication) {
        Long userId = (Long) authentication.getPrincipal();
        return users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Người dùng không tồn tại"));
    }

    private List<ListingView> views(List<Listing> listingList) {
        Map<Long, List<ConditionItem>> items = listingService.itemsByListing(listingList);
        return listingList.stream().map(l -> view(l, items.getOrDefault(l.getId(), List.of()))).toList();
    }

    private ListingView view(Listing listing, List<ConditionItem> items) {
        List<String> courseCodes = listingService.courseCodesByListing(List.of(listing))
                .getOrDefault(listing.getId(), List.of());
        return new ListingView(listing.getId(),
                listing.getBook() != null ? bookView(listing.getBook()) : null,
                listing.getType(), listing.getTitle(), listing.getAuthor(), listing.getIsbn(),
                listing.getPriceVnd(), listing.getConditionGrade(), listing.getOriginality(),
                listing.isAcceptCash(), listing.isAcceptTransfer(), listing.getCampusArea(),
                listing.getNote(), listing.getStatus(),
                listing.getSeller().getDisplayName(), listing.getSeller().isEmailVerified(),
                courseCodes, items, listing.getCreatedAt().toString(), listing.getExpiresAt().toString(),
                imagesOf(listing.getId()));
    }

    private List<ImageView> imagesOf(Long listingId) {
        return jdbc.sql("SELECT id, path, sort_order, is_illustration FROM listing_images "
                        + "WHERE listing_id = ? ORDER BY sort_order, id")
                .param(listingId)
                .query((rs, row) -> new ImageView(rs.getLong(1),
                        "/api/v1/images/listings/" + rs.getString(2), rs.getInt(3), rs.getBoolean(4)))
                .list();
    }

    private BookView bookView(Book book) {
        return new BookView(book.getId(), book.getTitle(), book.getAuthor(), book.getPublisher(), book.getEditionYear(), book.getIsbn(), book.getVerificationStatus());
    }
}
