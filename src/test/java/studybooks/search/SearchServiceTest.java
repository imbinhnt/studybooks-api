package studybooks.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;
import org.junit.jupiter.api.Test;
import studybooks.catalog.repository.CourseRepository;
import studybooks.search.dto.SearchItem;

class SearchServiceTest {

    /** Repository giả ghi lại tham số nhận được, tránh phụ thuộc mock framework cho lớp cụ thể. */
    static class FakeSearchRepository extends SearchRepository {
        String query;
        String university;
        String course;
        String orderBy;
        int limit;
        int offset;
        List<SearchItem> result = List.of();

        FakeSearchRepository() {
            super(null);
        }

        @Override
        public SearchPage search(String query, String university, String course, String grade, String type,
                                 String orderBy, int limit, int offset) {
            this.query = query;
            this.university = university;
            this.course = course;
            this.orderBy = orderBy;
            this.limit = limit;
            this.offset = offset;
            return new SearchPage(result, result.size());
        }
    }

    private SearchService serviceWith(FakeSearchRepository repository) {
        SearchDemandRepository demands = mock(SearchDemandRepository.class);
        CourseRepository courses = mock(CourseRepository.class);
        return new SearchService(repository, demands, courses);
    }

    @Test
    void normalizesParametersAndClampsPagination() {
        FakeSearchRepository repository = new FakeSearchRepository();
        SearchService service = serviceWith(repository);
        SearchService.SearchResult result = service.search("  mang  ", " HCMUE ", " COMP1015 ", "", "", "newest", -3, 500);
        assertEquals(0, result.page());
        assertEquals(50, result.size());
        assertEquals("mang", repository.query);
        assertEquals("HCMUE", repository.university);
        assertEquals("COMP1015", repository.course);
        assertEquals("created_at DESC, listing_id DESC", repository.orderBy);
        assertEquals(50, repository.limit);
        assertEquals(0, repository.offset);
    }

    @Test
    void unknownSortFallsBackToCourseFirstNewest() {
        FakeSearchRepository repository = new FakeSearchRepository();
        repository.result = List.of(new SearchItem(1L, 2L, "Sách", "Tác giả", 2021, "COMP1015",
                "Mạng máy tính", "HCMUE", "Trường Đại học Sư phạm TP.HCM", 100000, "GOOD",
                "SELL", "ORIGINAL", "TITLE", 1L, "Người bán", true, "2026-12-11T00:00:00Z", null, 0, 3, null, false, false));
        SearchService service = serviceWith(repository);
        SearchService.SearchResult result = service.search("", "", "", "", "", "drop_table", 0, 20);
        assertEquals(1, result.items().size());
        assertEquals("(match_reason = 'COURSE_CODE') DESC, created_at DESC", repository.orderBy);
    }

    @Test
    void priceSortMapsToWhitelistedOrderBy() {
        FakeSearchRepository repository = new FakeSearchRepository();
        SearchService service = serviceWith(repository);
        service.search("", "", "", "", "", "price_asc", 2, 10);
        assertEquals("(type <> 'SELL') ASC, price_vnd ASC, created_at DESC, listing_id DESC", repository.orderBy);
        assertEquals(10, repository.limit);
        assertEquals(20, repository.offset);
    }

    @Test
    void emptyResultRecordsUnmetDemand() {
        FakeSearchRepository repository = new FakeSearchRepository();
        SearchDemandRepository demands = mock(SearchDemandRepository.class);
        CourseRepository courses = mock(CourseRepository.class);
        SearchService service = new SearchService(repository, demands, courses);
        service.search("giao trinh khong co", "", "", "", "", "", 0, 20);
        verify(demands).save(any(SearchDemand.class));
        service.search("", "", "", "", "", "", 0, 20);
        verify(demands).save(any(SearchDemand.class));
    }
}
