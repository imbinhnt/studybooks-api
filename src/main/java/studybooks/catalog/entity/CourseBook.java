package studybooks.catalog.entity;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;

@Entity
@Table(name = "course_books")
public class CourseBook {

    @EmbeddedId
    private Id id;

    @ManyToOne
    @MapsId("courseId")
    @JoinColumn(name = "course_id")
    private Course course;

    @ManyToOne
    @MapsId("bookId")
    @JoinColumn(name = "book_id")
    private Book book;

    public Course getCourse() { return course; }
    public Book getBook() { return book; }

    @jakarta.persistence.Embeddable
    public static class Id implements Serializable {
        private Long courseId;
        private Long bookId;

        public Id() {}
        public Id(Long courseId, Long bookId) { this.courseId = courseId; this.bookId = bookId; }

        @Override public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Id other)) return false;
            return Objects.equals(courseId, other.courseId) && Objects.equals(bookId, other.bookId);
        }
        @Override public int hashCode() { return Objects.hash(courseId, bookId); }
    }
}
