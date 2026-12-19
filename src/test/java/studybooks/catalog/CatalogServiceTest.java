package studybooks.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import studybooks.catalog.dto.CatalogDtos.StatsView;
import studybooks.catalog.entity.Faculty;
import studybooks.catalog.entity.University;
import studybooks.catalog.repository.BookRepository;
import studybooks.catalog.repository.CourseRepository;
import studybooks.catalog.repository.FacultyRepository;

@ExtendWith(MockitoExtension.class)
class CatalogServiceTest {

    @Mock
    private FacultyRepository faculties;
    @Mock
    private CourseRepository courses;
    @Mock
    private BookRepository books;

    @InjectMocks
    private CatalogService service;

    @Test
    void statsCountsDistinctUniversities() {
        University hcmue = new University();
        setId(hcmue, 1L);
        Faculty fit = new Faculty();
        setUniversity(fit, hcmue);
        Faculty math = new Faculty();
        setUniversity(math, hcmue);
        when(faculties.findAll()).thenReturn(List.of(fit, math));
        when(faculties.count()).thenReturn(2L);
        when(courses.count()).thenReturn(40L);
        when(books.count()).thenReturn(22L);
        StatsView stats = service.stats();
        assertEquals(1, stats.universities());
        assertEquals(2, stats.faculties());
        assertEquals(40, stats.courses());
        assertEquals(22, stats.books());
    }

    private void setId(University u, Long id) {
        try {
            var f = University.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(u, id);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void setUniversity(Faculty faculty, University university) {
        try {
            var f = Faculty.class.getDeclaredField("university");
            f.setAccessible(true);
            f.set(faculty, university);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
