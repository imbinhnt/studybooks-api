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
import studybooks.listing.dto.ListingDtos.CreateListingRequest;

@Service
public class ListingService {

    public static final Set<String> REQUIRED_ITEMS = Set.of("cover", "spine", "pages", "handwriting");
    public static final Set<String> GRADES = Set.of("LIKE_NEW", "GOOD", "FAIR", "WORN");
    public static final Set<String> TYPES = Set.of("SELL", "EXCHANGE", "GIFT");

    private final ListingRepository listings;
    private final ListingConditionItemRepository conditionItems;
    private final ListingCourseRepository listingCourses;
    private final BookRepository books;
    private final CourseRepository courses;
    private final studybooks.catalog.repository.CourseBookRepository courseBooks;

    public ListingService(ListingRepository listings, ListingConditionItemRepository conditionItems,
                          ListingCourseRepository listingCourses, BookRepository books, CourseRepository courses,
                          studybooks.catalog.repository.CourseBookRepository courseBooks) {
        this.listings = listings;
        this.conditionItems = conditionItems;
        this.listingCourses = listingCourses;
        this.books = books;
        this.courses = courses;
        this.courseBooks = courseBooks;
    }

    @Transactional
    public Listing create(User seller, CreateListingRequest req, List<ConditionItem> items) {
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
        Listing saved = listings.save(listing);
        attached.forEach(c -> listingCourses.save(new ListingCourse(saved, c)));
        items.forEach(i -> conditionItems.save(new ListingConditionItem(saved, i.itemCode(), i.valueCode())));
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

    private List<Listing> listingsForCourse(Course course) {
        return listingCourses.findByCourse(course).stream()
                .map(ListingCourse::getListing)
                .filter(l -> "AVAILABLE".equals(l.getStatus()))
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
