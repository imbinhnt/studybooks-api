package studybooks.search;

import java.text.Normalizer;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import studybooks.common.ApiException;
import studybooks.catalog.repository.CourseRepository;
import studybooks.search.dto.SearchItem;

@Service
public class SearchService {

    private static final int MAX_PAGE_SIZE = 50;

    private final SearchRepository repository;
    private final SearchDemandRepository demands;
    private final CourseRepository courses;

    public SearchService(SearchRepository repository, SearchDemandRepository demands, CourseRepository courses) {
        this.repository = repository;
        this.demands = demands;
        this.courses = courses;
    }

    public record SearchResult(List<SearchItem> items, int page, int size, long total) {}

    public SearchResult search(String query, String university, String course, String grade, String type, String sort,
                               int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        // Whitelist sắp xếp: chuỗi người dùng không bao giờ nối thẳng vào SQL.
        // Tin đổi/tặng không có giá bán nên luôn xếp cuối khi sắp theo giá;
        // giá bằng nhau thì tin mới hơn trước để thứ tự ổn định.
        String orderBy = switch (sort == null ? "" : sort) {
            case "price_asc" -> "(type <> 'SELL') ASC, price_vnd ASC, created_at DESC, listing_id DESC";
            case "price_desc" -> "(type <> 'SELL') ASC, price_vnd DESC, created_at DESC, listing_id DESC";
            case "newest" -> "created_at DESC, listing_id DESC";
            case "relevance" -> "(match_reason = 'COURSE_CODE') DESC, (match_reason = 'COURSE_NAME') DESC, created_at DESC";
            // FR-SRCH-08: khop mon chinh xac truoc, sau do theo do moi.
            default -> "(match_reason = 'COURSE_CODE') DESC, created_at DESC";
        };
        String listingType = normalize(type).toUpperCase();
        if (!listingType.isEmpty() && !java.util.Set.of("SELL", "EXCHANGE", "GIFT").contains(listingType)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LISTING_TYPE",
                    "Loại tin không hợp lệ; hãy chọn bán, đổi hoặc tặng");
        }
        String q = normalize(query);
        String universityCode = normalize(university);
        String courseCode = normalize(course);
        SearchRepository.SearchPage found = repository.search(
                q, universityCode, courseCode, normalize(grade), listingType, orderBy, safeSize, safePage * safeSize);
        List<SearchItem> items = found.items();
        if (items.isEmpty() && safePage == 0 && (!q.isEmpty() || !courseCode.isEmpty())) {
            recordDemand(q, universityCode, courseCode);
        }
        return new SearchResult(items, safePage, safeSize, found.total());
    }

    /** FR-SRCH-07: tim khong co ket qua ghi nhan nhu cau theo mon lam tin hieu tuyen nguon cung. */
    private void recordDemand(String q, String universityCode, String courseCode) {
        var matches = courses.findForSearchDemand(courseCode.isEmpty() ? q.toUpperCase() : courseCode, universityCode);
        // Một mã môn có thể thuộc nhiều khoa. Chỉ gắn nhu cầu khi xác định được duy nhất một học phần.
        var course = matches.size() == 1 ? matches.getFirst() : null;
        demands.save(new SearchDemand(course, stripDiacritics(q)));
    }

    private String stripDiacritics(String value) {
        String n = Normalizer.normalize(value, Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "").toLowerCase();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
