package studybooks.listing;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.auth.User;
import studybooks.catalog.entity.Book;
import studybooks.catalog.entity.Course;
import studybooks.catalog.repository.BookRepository;
import studybooks.catalog.repository.CourseRepository;
import studybooks.common.ApiException;
import studybooks.listing.dto.ListingDtos.ConditionItem;
import studybooks.audit.AuditService;
import studybooks.listing.dto.ListingDtos.CreateListingRequest;
import studybooks.listing.dto.ListingDtos.UpdateListingRequest;

@Service
public class ListingService {

    public static final Set<String> REQUIRED_ITEMS = Set.of("cover", "spine", "pages", "handwriting");
    public static final Set<String> GRADES = Set.of("LIKE_NEW", "GOOD", "FAIR", "WORN");
    public static final Set<String> TYPES = Set.of("SELL", "EXCHANGE", "GIFT");
    // Trần hợp lý cho giáo trình cũ (QA16-09): chặn giá phi lý và nội dung quá dài,
    // vẫn rộng hơn nhiều so với tin demo hiện có (giá tối đa 160.000đ, tiêu đề 98 ký tự).
    public static final long MAX_PRICE_VND = 5_000_000L;
    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_NOTE_LENGTH = 2_000;

    private final ListingRepository listings;
    private final ListingConditionItemRepository conditionItems;
    private final ListingCourseRepository listingCourses;
    private final BookRepository books;
    private final CourseRepository courses;
    private final studybooks.catalog.repository.CourseBookRepository courseBooks;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;
    private final AuditService audit;
    private final WantService wants;

    public ListingService(ListingRepository listings, ListingConditionItemRepository conditionItems,
                          ListingCourseRepository listingCourses, BookRepository books, CourseRepository courses,
                          studybooks.catalog.repository.CourseBookRepository courseBooks,
                          org.springframework.jdbc.core.simple.JdbcClient jdbc, AuditService audit,
                          WantService wants) {
        this.listings = listings;
        this.conditionItems = conditionItems;
        this.listingCourses = listingCourses;
        this.books = books;
        this.courses = courses;
        this.courseBooks = courseBooks;
        this.jdbc = jdbc;
        this.audit = audit;
        this.wants = wants;
    }

    @Transactional
    public Listing create(User seller, CreateListingRequest req, List<ConditionItem> items) {
        requireNoteLength(req.note());
        ContactFilter.requireNoContact(req.note());
        String type = req.type() == null || req.type().isBlank() ? "SELL" : req.type();
        if (!TYPES.contains(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LISTING_TYPE", "Loại tin không hợp lệ");
        }
        if (!GRADES.contains(req.conditionGrade())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CONDITION_GRADE", "Mức tình trạng không hợp lệ");
        }
        Set<String> provided = items.stream().map(ConditionItem::itemCode).collect(Collectors.toSet());
        if (!provided.containsAll(REQUIRED_ITEMS)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_CONDITION_ITEMS",
                    "Checklist tình trạng thiếu mục bắt buộc: bìa, gáy, trang, ghi chú/highlight");
        }
        String originality = req.originality() == null || req.originality().isBlank() ? "ORIGINAL" : req.originality();
        if ("PHOTO".equals(originality)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PHOTO_NOT_ALLOWED",
                    "Chính sách hiện tại chỉ nhận sách bản gốc. Tin khai báo bản photo/sao chép chưa được đăng.");
        }
        if (!"ORIGINAL".equals(originality)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ORIGINALITY", "Khai báo bản sách không hợp lệ");
        }
        long price = switch (type) {
            case "SELL" -> {
                if (req.priceVnd() <= 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRICE", "Giá tin bán phải lớn hơn 0");
                }
                if (req.priceVnd() > MAX_PRICE_VND) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRICE",
                            "Giá tin bán tối đa 5.000.000đ cho giáo trình cũ");
                }
                yield req.priceVnd();
            }
            case "GIFT" -> 0L;
            default -> 0L;
        };
        Book book = null;
        if (req.bookId() != null) {
            book = books.findById(req.bookId())
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOK_NOT_FOUND", "Không tìm thấy sách chuẩn"));
        }
        String title = req.title() != null && !req.title().isBlank() ? req.title().trim()
                : book != null ? book.getTitle() : null;
        if (title == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TITLE_REQUIRED",
                    "Hãy chọn sách chuẩn trong danh mục hoặc nhập tên sách");
        }
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TITLE_TOO_LONG",
                    "Tên sách tối đa 200 ký tự");
        }
        List<Course> attached = resolveCourses(req, book);
        if (attached.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COURSE_REQUIRED", "Tin phải gắn với ít nhất một môn học");
        }
        Listing listing = new Listing(seller, book, price, req.conditionGrade(), req.note());
        listing.setType(type);
        listing.setTitle(title);
        listing.setAuthor(req.author() != null ? req.author() : book != null ? book.getAuthor() : null);
        listing.setIsbn(req.isbn() != null ? req.isbn() : book != null ? book.getIsbn() : null);
        listing.setOriginality(originality);
        listing.setAcceptCash(req.acceptCash() == null || req.acceptCash());
        listing.setAcceptTransfer(req.acceptTransfer() != null && req.acceptTransfer());
        listing.setCampusArea(req.campusArea());
        // Flush truoc khi truy van khop nhu cau bang JDBC: JPA save chua ghi xuong DB
        // thi listing_courses chua thay duoc, thong bao nguoi tim sach bi mat.
        Listing saved = listings.save(listing);
        attached.forEach(c -> listingCourses.save(new ListingCourse(saved, c)));
        listingCourses.flush();
        items.forEach(i -> conditionItems.save(new ListingConditionItem(saved, i.itemCode(), i.valueCode())));
        if (wants != null) wants.onListingAvailable(saved.getId());
        return saved;
    }

    private List<Course> resolveCourses(CreateListingRequest req, Book book) {
        if (req.courseCodes() != null && !req.courseCodes().isEmpty()) {
            return req.courseCodes().stream()
                    .map(code -> courses.findByCode(code).orElseThrow(
                            () -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy môn học")))
                    .toList();
        }
        if (book != null) {
            return courseBooks.findByBook(book).stream().map(cb -> cb.getCourse()).toList();
        }
        return List.of();
    }

    public List<Listing> myListings(User seller) {
        return listings.findBySellerOrderByCreatedAtDesc(seller);
    }

    public List<Listing> listingsForCourse(String courseCode) {
        List<Course> matches = courses.findAllByCode(courseCode);
        if (matches.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Không tìm thấy môn học");
        }
        if (matches.size() > 1) {
            throw new ApiException(HttpStatus.CONFLICT, "AMBIGUOUS_COURSE_CODE",
                    "Mã môn " + courseCode + " có ở nhiều trường; hãy mở trang học phần kèm mã trường");
        }
        return listingsForCourse(matches.get(0));
    }

    public List<Listing> listingsForCourse(String universityCode, String courseCode) {
        Course course = courses.findByUniversityAndCode(universityCode, courseCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND",
                        "Không tìm thấy học phần " + courseCode + " tại trường " + universityCode.toUpperCase()));
        return listingsForCourse(course);
    }

    // --- Quản lý tin của mình: sửa, rút, gia hạn ---
    // Kiểm tra sở hữu trên từng đối tượng (owner column seller_id so với principal),
    // không chỉ dựa vào giao diện ẩn nút.

    @Transactional
    public Listing updateOwn(User owner, Long id, UpdateListingRequest req, List<ConditionItem> items) {
        Listing listing = requireOwnManageable(owner, id);
        requireNoteLength(req.note());
        ContactFilter.requireNoContact(req.note());
        if (!GRADES.contains(req.conditionGrade())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CONDITION_GRADE", "Mức tình trạng không hợp lệ");
        }
        Set<String> provided = items.stream().map(ConditionItem::itemCode).collect(Collectors.toSet());
        if (!provided.containsAll(REQUIRED_ITEMS)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_CONDITION_ITEMS",
                    "Checklist tình trạng thiếu mục bắt buộc: bìa, gáy, trang, ghi chú/highlight");
        }
        long price = "SELL".equals(listing.getType()) ? req.priceVnd() : 0L;
        if ("SELL".equals(listing.getType()) && price <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRICE", "Giá tin bán phải lớn hơn 0");
        }
        if ("SELL".equals(listing.getType()) && price > MAX_PRICE_VND) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRICE",
                    "Giá tin bán tối đa 5.000.000đ cho giáo trình cũ");
        }
        String before = "giá " + listing.getPriceVnd() + ", tình trạng " + listing.getConditionGrade();
        listing.setPriceVnd(price);
        listing.setConditionGrade(req.conditionGrade());
        listing.setNote(req.note());
        listing.setCampusArea(req.campusArea());
        listing.setAcceptCash(req.acceptCash() == null || req.acceptCash());
        listing.setAcceptTransfer(req.acceptTransfer() != null && req.acceptTransfer());
        listing.setUpdatedAt(java.time.Instant.now());
        conditionItems.deleteAll(conditionItems.findByListing(listing));
        conditionItems.flush();
        items.forEach(i -> conditionItems.save(new ListingConditionItem(listing, i.itemCode(), i.valueCode())));
        Listing saved = listings.save(listing);
        audit.record("LISTING_UPDATED", id, listing.getStatus(), listing.getStatus(), owner.getId(),
                "Chủ tin sửa tin (" + before + " -> giá " + price + ", tình trạng " + req.conditionGrade() + ")");
        return saved;
    }

    @Transactional
    public Listing withdrawOwn(User owner, Long id) {
        Listing listing = requireOwnManageable(owner, id);
        listing.setStatus("WITHDRAWN");
        listing.setUpdatedAt(java.time.Instant.now());
        Listing saved = listings.save(listing);
        audit.record("LISTING_WITHDRAWN", id, "AVAILABLE", "WITHDRAWN", owner.getId(),
                "Chủ tin rút tin khỏi sàn");
        return saved;
    }

    /**
     * Gia hạn đặt hạn thành hiện tại + 30 ngày (QA16-08): bấm nhiều lần không
     * cộng dồn, hạn không bao giờ vượt quá 30 ngày kể từ lúc gia hạn.
     */
    @Transactional
    public Listing renewOwn(User owner, Long id) {
        Listing listing = requireOwn(owner, id);
        if (!"AVAILABLE".equals(listing.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_NOT_RENEWABLE",
                    "Chỉ gia hạn được tin đang sẵn có; tin đang giao dịch, đã rút hoặc đã ẩn không gia hạn được");
        }
        requireNoOpenOrder(id);
        java.time.Instant now = java.time.Instant.now();
        listing.setExpiresAt(now.plus(java.time.Duration.ofDays(30)));
        listing.setUpdatedAt(now);
        Listing saved = listings.save(listing);
        audit.record("LISTING_RENEWED", id, listing.getStatus(), listing.getStatus(), owner.getId(),
                "Chủ tin gia hạn tới 30 ngày từ hiện tại, hạn mới " + listing.getExpiresAt());
        if (wants != null) wants.onListingAvailable(saved.getId());
        return saved;
    }

    private void requireNoteLength(String note) {
        if (note != null && note.length() > MAX_NOTE_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NOTE_TOO_LONG",
                    "Mô tả tin tối đa 2.000 ký tự");
        }
    }

    private Listing requireOwn(User owner, Long id) {
        Listing listing = listings.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND",
                        "Tin không tồn tại"));
        if (!listing.getSeller().getId().equals(owner.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_LISTING_OWNER",
                    "Bạn chỉ thao tác được trên tin của chính mình");
        }
        return listing;
    }

    private Listing requireOwnManageable(User owner, Long id) {
        Listing listing = requireOwn(owner, id);
        if (!"AVAILABLE".equals(listing.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_NOT_AVAILABLE",
                    "Chỉ sửa hoặc rút được tin đang sẵn có; tin đang giao dịch, đã rút hoặc đã ẩn thì không");
        }
        requireNoOpenOrder(id);
        return listing;
    }

    private void requireNoOpenOrder(Long listingId) {
        Integer open = jdbc.sql(
                        "SELECT COUNT(*) FROM orders WHERE (listing_id = ? OR offered_listing_id = ?) "
                                + "AND status NOT IN ('REJECTED','COMPLETED','EXPIRED','CANCELLED')")
                .params(listingId, listingId).query(Integer.class).single();
        if (open != null && open > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_HAS_OPEN_ORDER",
                    "Tin đang có giao dịch chưa kết thúc nên không sửa, rút hoặc gia hạn được");
        }
    }

    private List<Listing> listingsForCourse(Course course) {
        return listingCourses.findByCourse(course).stream()
                .map(ListingCourse::getListing)
                .filter(l -> "AVAILABLE".equals(l.getStatus()) && l.getExpiresAt().isAfter(java.time.Instant.now()))
                .toList();
    }

    public Map<Long, List<ConditionItem>> itemsByListing(List<Listing> listingList) {
        if (listingList.isEmpty()) return Map.of();
        return conditionItems.findByListingIn(listingList).stream()
                .collect(Collectors.groupingBy(i -> i.getListingId(),
                        Collectors.mapping(i -> new ConditionItem(i.getItemCode(), i.getValueCode()), Collectors.toList())));
    }

    public Map<Long, List<String>> courseCodesByListing(List<Listing> listingList) {
        if (listingList.isEmpty()) return Map.of();
        return listingCourses.findByListingIn(listingList).stream()
                .collect(Collectors.groupingBy(lc -> lc.getListing().getId(),
                        Collectors.mapping(lc -> lc.getCourse().getCode(), Collectors.toList())));
    }
}
