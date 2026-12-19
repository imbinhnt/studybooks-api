package studybooks.catalog.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "books")
public class Book {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String title;
    private String author;
    private String publisher;

    @Column(name = "edition_year")
    private Integer editionYear;

    private String isbn;

    @Column(name = "verification_status")
    private String verificationStatus;

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getAuthor() { return author; }
    public String getPublisher() { return publisher; }
    public Integer getEditionYear() { return editionYear; }
    public String getIsbn() { return isbn; }
    public String getVerificationStatus() { return verificationStatus; }
}
