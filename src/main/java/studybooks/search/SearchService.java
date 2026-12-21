package studybooks.search;

import java.text.Normalizer;
import java.util.List;
import org.springframework.stereotype.Service;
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

    public record SearchResult(List<SearchItem> items, int page, int size) {}

    public SearchResult search(String query, String university, String course, String grade, String sort,
                               int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String orderBy = switch (sort == null ? "" : sort) {
            case "price_asc" -> "price_vnd ASC";
            case "price_desc" -> "price_vnd DESC";
            case "relevance" -> "(match_reason = 'COURSE_CODE') DESC, (match_reason = 'COURSE_NAME') DESC, created_at DESC";
            // FR-SRCH-08: khop mon chinh xac truoc, sau do theo do moi.
            default -> "(match_reason = 'COURSE_CODE') DESC, created_at DESC";
        };
        String q = normalize(query);
        String universityCode = normalize(university);
        String courseCode = normalize(course);
        List<SearchItem> items = repository.search(
                q, universityCode, courseCode, normalize(grade), orderBy, safeSize, safePage * safeSize);
        if (items.isEmpty() && safePage == 0 && (!q.isEmpty() || !courseCode.isEmpty())) {
            recordDemand(q, universityCode, courseCode);
        }
        return new SearchResult(items, safePage, safeSize);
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
