package studybooks.listing;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.io.Serializable;
import studybooks.catalog.entity.Course;

@Entity
@Table(name = "listing_courses")
@IdClass(ListingCourse.Key.class)
public class ListingCourse {

    public static class Key implements Serializable {
        private Long listing;
        private Long course;
    }

    @Id
    @ManyToOne
    @JoinColumn(name = "listing_id")
    private Listing listing;

    @Id
    @ManyToOne
    @JoinColumn(name = "course_id")
    private Course course;

    public ListingCourse() {}

    public ListingCourse(Listing listing, Course course) {
        this.listing = listing;
        this.course = course;
    }

    public Listing getListing() { return listing; }
    public Course getCourse() { return course; }
}
