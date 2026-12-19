package studybooks.search;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import studybooks.catalog.entity.Course;

/** Nhu cau chua duoc dap ung ghi nhan khi tim khong co ket qua (FR-SRCH-07). */
@Entity
@Table(name = "search_demands")
public class SearchDemand {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "course_id")
    private Course course;

    @Column(name = "keyword_normalized")
    private String keywordNormalized;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public SearchDemand() {}

    public SearchDemand(Course course, String keywordNormalized) {
        this.course = course;
        this.keywordNormalized = keywordNormalized;
    }
}
