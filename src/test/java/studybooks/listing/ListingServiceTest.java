package studybooks.listing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import studybooks.auth.User;
import studybooks.catalog.entity.Book;
import studybooks.catalog.entity.Course;
import studybooks.catalog.entity.CourseBook;
import studybooks.catalog.repository.BookRepository;
import studybooks.catalog.repository.CourseBookRepository;
import studybooks.catalog.repository.CourseRepository;
import studybooks.common.ApiException;
import studybooks.listing.dto.ListingDtos.ConditionItem;
import studybooks.listing.dto.ListingDtos.CreateListingRequest;

@ExtendWith(MockitoExtension.class)
class ListingServiceTest {

    @Mock
    private ListingRepository listings;
    @Mock
    private ListingConditionItemRepository conditionItems;
    @Mock
    private ListingCourseRepository listingCourses;
    @Mock
    private BookRepository books;
    @Mock
    private CourseRepository courses;
    @Mock
    private CourseBookRepository courseBooks;

    @InjectMocks
    private ListingService service;

    private final User seller = new User("ban@student.hcmue.edu.vn", "hash", "Người Bán", null, true);

    private List<ConditionItem> fullChecklist() {
        return List.of(
                new ConditionItem("cover", "good"),
                new ConditionItem("spine", "good"),
                new ConditionItem("pages", "clean"),
                new ConditionItem("handwriting", "none"));
    }

    private CreateListingRequest sellRequest(Long bookId, long price, String grade) {
        return new CreateListingRequest(bookId, "SELL", null, null, null, null, price, grade,
                "ORIGINAL", true, false, null, "", List.of());
    }

    @Test
    void missingRequiredChecklistItemIsRejected() {
        ApiException ex = assertThrows(ApiException.class, () ->
                service.create(seller, sellRequest(1L, 100000, "GOOD"), List.of(new ConditionItem("cover", "good"))));
        assertEquals("MISSING_CONDITION_ITEMS", ex.getCode());
    }

    @Test
    void invalidGradeIsRejected() {
        ApiException ex = assertThrows(ApiException.class, () ->
                service.create(seller, sellRequest(1L, 100000, "PERFECT"), fullChecklist()));
        assertEquals("INVALID_CONDITION_GRADE", ex.getCode());
    }

    @Test
    void unknownBookIsRejected() {
        when(books.findById(99L)).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class, () ->
                service.create(seller, sellRequest(99L, 100000, "GOOD"), fullChecklist()));
        assertEquals("BOOK_NOT_FOUND", ex.getCode());
    }

    @Test
    void photoListingIsRejectedByPolicy() {
        CreateListingRequest req = new CreateListingRequest(1L, "SELL", null, null, null, null, 100000, "GOOD",
                "PHOTO", true, false, null, "", List.of());
        ApiException ex = assertThrows(ApiException.class, () -> service.create(seller, req, fullChecklist()));
        assertEquals("PHOTO_NOT_ALLOWED", ex.getCode());
    }

    private Book titledBook() {
        Book book = new Book();
        try {
            var f = Book.class.getDeclaredField("title");
            f.setAccessible(true);
            f.set(book, "Giao trinh mau");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return book;
    }

    private CourseBook courseBookOf(Course course) {
        CourseBook cb = new CourseBook();
        try {
            var f = CourseBook.class.getDeclaredField("course");
            f.setAccessible(true);
            f.set(cb, course);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return cb;
    }

    @Test
    void giftListingForcesZeroPrice() {
        Book book = titledBook();
        Course course = new Course();
        when(books.findById(1L)).thenReturn(Optional.of(book));
        when(courseBooks.findByBook(book)).thenReturn(List.of(courseBookOf(course)));
        when(listings.save(any(Listing.class))).thenAnswer(inv -> inv.getArgument(0));
        CreateListingRequest req = new CreateListingRequest(1L, "GIFT", null, null, null, null, 50000, "GOOD",
                "ORIGINAL", true, false, null, "", List.of());
        Listing created = service.create(seller, req, fullChecklist());
        assertEquals(0, created.getPriceVnd());
        assertEquals("GIFT", created.getType());
    }

    @Test
    void validListingIsCreated() {
        Book book = titledBook();
        Course course = new Course();
        when(books.findById(1L)).thenReturn(Optional.of(book));
        when(courseBooks.findByBook(book)).thenReturn(List.of(courseBookOf(course)));
        when(listings.save(any(Listing.class))).thenAnswer(inv -> inv.getArgument(0));
        Listing created = service.create(seller, sellRequest(1L, 100000, "GOOD"), fullChecklist());
        assertEquals(100000, created.getPriceVnd());
        assertEquals("AVAILABLE", created.getStatus());
    }
}
