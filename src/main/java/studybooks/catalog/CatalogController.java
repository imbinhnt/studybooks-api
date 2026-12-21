package studybooks.catalog;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping("/faculties")
    public Map<String, Object> faculties() {
        return Map.of("data", catalogService.facultiesWithCourses());
    }

    @GetMapping("/faculties/summary")
    public Map<String, Object> facultySummaries() {
        return Map.of("data", catalogService.facultySummaries());
    }

    @GetMapping("/faculties/{code}/courses")
    public Map<String, Object> coursesOfFaculty(@PathVariable String code) {
        return Map.of("data", catalogService.coursesOfFaculty(code));
    }

    @GetMapping("/courses/{code}")
    public Map<String, Object> courseDetail(@PathVariable String code) {
        return Map.of("data", catalogService.courseDetail(code));
    }

    @GetMapping("/universities/{university}/courses/{code}")
    public Map<String, Object> courseDetail(@PathVariable String university, @PathVariable String code) {
        return Map.of("data", catalogService.courseDetail(university, code));
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return Map.of("data", catalogService.stats());
    }
}
