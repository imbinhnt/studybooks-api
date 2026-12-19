package studybooks.catalog.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import studybooks.catalog.entity.University;


public interface UniversityRepository extends JpaRepository<University, Long> {
}
