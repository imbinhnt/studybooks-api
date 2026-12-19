package studybooks.catalog.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import studybooks.catalog.entity.CourseBook;
import studybooks.catalog.entity.Course;


public interface CourseBookRepository extends JpaRepository<CourseBook, CourseBook.Id> {
    List<CourseBook> findByCourse(Course course);

    List<CourseBook> findByBook(studybooks.catalog.entity.Book book);
}
