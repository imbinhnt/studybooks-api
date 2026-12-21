package studybooks.search;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/search")
    public Map<String, Object> search(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String university,
            @RequestParam(defaultValue = "") String course,
            @RequestParam(defaultValue = "") String grade,
            @RequestParam(defaultValue = "") String type,
            @RequestParam(defaultValue = "") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        SearchService.SearchResult result = searchService.search(q, university, course, grade, type, sort, page, size);
        return Map.of(
                "data", result.items(),
                "meta", Map.of("page", result.page(), "size", result.size(), "returned", result.items().size(),
                        "total", result.total()));
    }
}
