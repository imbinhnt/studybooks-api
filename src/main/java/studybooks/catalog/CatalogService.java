package studybooks.catalog;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.catalog.dto.CatalogDtos.CourseView;
import studybooks.catalog.dto.CatalogDtos.CourseDetailView;
import studybooks.catalog.dto.CatalogDtos.FacultySummaryView;
import studybooks.catalog.dto.CatalogDtos.FacultyView;
import studybooks.catalog.dto.CatalogDtos.StatsView;
import studybooks.catalog.entity.Course;
import studybooks.catalog.repository.BookRepository;
import studybooks.catalog.repository.CourseRepository;
import studybooks.catalog.repository.FacultyRepository;
import studybooks.common.ApiException;
import studybooks.listing.ListingRepository;

@Service
public class CatalogService {

    private final FacultyRepository faculties;
    private final CourseRepository courses;
    private final BookRepository books;
    private final ListingRepository listings;

    public CatalogService(FacultyRepository faculties, CourseRepository courses, BookRepository books,
                          ListingRepository listings) {
        this.faculties = faculties;
        this.courses = courses;
        this.books = books;
        this.listings = listings;
    }

    private Map<Long, Long> listingCounts() {
        return listings.countActivePerCourse().stream()
                .collect(Collectors.toMap(r -> (Long) r[0], r -> (Long) r[1]));
    }

    private CourseView toView(Course c, Map<Long, Long> bookCounts, Map<Long, Long> listingCounts) {
        return new CourseView(c.getCode(), c.getName(), c.getSlug(), c.getCredits(),
                c.getTypicalSemester(), c.getCourseType(),
                bookCounts.getOrDefault(c.getId(), 0L), listingCounts.getOrDefault(c.getId(), 0L));
    }

    @Transactional(readOnly = true)
    public List<FacultySummaryView> facultySummaries() {
        Map<Long, Long> listingCounts = listingCounts();
        Map<Long, List<Course>> byFaculty = courses.findAllByOrderByCodeAsc().stream()
                .collect(Collectors.groupingBy(c -> c.getFaculty().getId()));
        return faculties.findAllByOrderByCodeAsc().stream()
                .map(f -> {
                    List<Course> cs = byFaculty.getOrDefault(f.getId(), List.of());
                    long active = cs.stream().mapToLong(c -> listingCounts.getOrDefault(c.getId(), 0L)).sum();
                    return new FacultySummaryView(f.getCode(), f.getName(), f.getSlug(),
                            f.getUniversity().getCode(), f.getUniversity().getName(), cs.size(), active);
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CourseView> coursesOfFaculty(String facultyCode) {
        boolean exists = faculties.findAllByOrderByCodeAsc().stream()
                .anyMatch(f -> f.getCode().equals(facultyCode));
        if (!exists) {
            throw new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "FACULTY_NOT_FOUND", "Không tìm thấy khoa");
        }
        Map<Long, Long> bookCounts = courses.countBooksPerCourse().stream()
                .collect(Collectors.toMap(r -> (Long) r[0], r -> (Long) r[1]));
        Map<Long, Long> listingCounts = listingCounts();
        return courses.findByFacultyCodeOrderByCodeAsc(facultyCode).stream()
                .map(c -> toView(c, bookCounts, listingCounts))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<FacultyView> facultiesWithCourses() {
        Map<Long, Long> bookCounts = courses.countBooksPerCourse().stream()
                .collect(Collectors.toMap(r -> (Long) r[0], r -> (Long) r[1]));
        Map<Long, List<Course>> byFaculty = courses.findAllByOrderByCodeAsc().stream()
                .collect(Collectors.groupingBy(c -> c.getFaculty().getId()));
        return faculties.findAllByOrderByCodeAsc().stream()
                .map(f -> new FacultyView(
                        f.getCode(), f.getName(), f.getSlug(),
                        f.getUniversity().getCode(), f.getUniversity().getName(),
                        byFaculty.getOrDefault(f.getId(), List.of()).stream()
                                .map(c -> toView(c, bookCounts, listingCounts()))
                                .toList()))
                .toList();
    }

    @Transactional(readOnly = true)
    public StatsView stats() {
        long universities = faculties.findAll().stream()
                .map(f -> f.getUniversity().getId()).distinct().count();
        return new StatsView(universities, faculties.count(), courses.count(), books.count());
    }

    /** Học phần của đúng một trường; mã trường sai hoặc mã môn không có ở trường đó đều 404 rõ ràng. */
    public Course resolveCourse(String universityCode, String courseCode) {
        return courses.findByUniversityAndCode(universityCode, courseCode)
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND,
                        "COURSE_NOT_FOUND",
                        "Không tìm thấy học phần " + courseCode + " tại trường " + universityCode.toUpperCase()));
    }

    @Transactional(readOnly = true)
    public CourseDetailView courseDetail(String universityCode, String courseCode) {
        Course c = resolveCourse(universityCode, courseCode);
        Map<Long, Long> bookCounts = courses.countBooksPerCourse().stream()
                .collect(Collectors.toMap(r -> (Long) r[0], r -> (Long) r[1]));
        return new CourseDetailView(c.getCode(), c.getName(), c.getSlug(), c.getCredits(),
                c.getTypicalSemester(), c.getCourseType(),
                c.getFaculty().getCode(), c.getFaculty().getName(),
                c.getFaculty().getUniversity().getCode(), c.getFaculty().getUniversity().getName(),
                bookCounts.getOrDefault(c.getId(), 0L),
                listingCounts().getOrDefault(c.getId(), 0L));
    }

    /** Đường cũ chỉ theo mã môn: trùng mã giữa các trường thì báo rõ, không trả bừa một trường. */
    @Transactional(readOnly = true)
    public CourseDetailView courseDetail(String courseCode) {
        List<Course> matches = courses.findAllByCode(courseCode);
        if (matches.isEmpty()) {
            throw new ApiException(org.springframework.http.HttpStatus.NOT_FOUND,
                    "COURSE_NOT_FOUND", "Không tìm thấy môn học");
        }
        if (matches.size() > 1) {
            throw new ApiException(org.springframework.http.HttpStatus.CONFLICT, "AMBIGUOUS_COURSE_CODE",
                    "Mã môn " + courseCode + " có ở nhiều trường; hãy mở trang học phần kèm mã trường");
        }
        Course only = matches.get(0);
        return courseDetail(only.getFaculty().getUniversity().getCode(), only.getCode());
    }
}
