package studybooks.listing;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ListingCourseRepository extends JpaRepository<ListingCourse, ListingCourse.Key> {

    List<ListingCourse> findByListingIn(List<Listing> listings);

    List<ListingCourse> findByCourse(studybooks.catalog.entity.Course course);
}
