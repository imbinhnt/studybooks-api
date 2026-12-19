package studybooks.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "courses")
public class Course {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "faculty_id")
    private Faculty faculty;

    private String code;
    private String name;
    private String slug;
    private int credits;

    @Column(name = "typical_semester")
    private Integer typicalSemester;

    @Column(name = "course_type")
    private String courseType;

    public Long getId() { return id; }
    public Faculty getFaculty() { return faculty; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getSlug() { return slug; }
    public int getCredits() { return credits; }
    public Integer getTypicalSemester() { return typicalSemester; }
    public String getCourseType() { return courseType; }
}
