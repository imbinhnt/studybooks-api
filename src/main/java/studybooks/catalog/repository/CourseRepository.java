package studybooks.catalog.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import studybooks.catalog.entity.Course;

import org.springframework.data.jpa.repository.Query;

public interface CourseRepository extends JpaRepository<Course, Long> {
    java.util.Optional<Course> findByCode(String code);

    List<Course> findAllByOrderByCodeAsc();

    List<Course> findByFacultyCodeOrderByCodeAsc(String facultyCode);

    @Query("SELECT c.id, COUNT(cb.book) FROM Course c LEFT JOIN CourseBook cb ON cb.course = c GROUP BY c.id")
    List<Object[]> countBooksPerCourse();
}
