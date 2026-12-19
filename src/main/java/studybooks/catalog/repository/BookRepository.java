package studybooks.catalog.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import studybooks.catalog.entity.Book;


public interface BookRepository extends JpaRepository<Book, Long> {
}
