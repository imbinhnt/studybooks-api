package studybooks.catalog.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import studybooks.catalog.entity.Faculty;


public interface FacultyRepository extends JpaRepository<Faculty, Long> {
    List<Faculty> findAllByOrderByCodeAsc();
}
