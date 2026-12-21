package studybooks.listing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import studybooks.auth.User;
import studybooks.catalog.entity.Book;

@Entity
@Table(name = "listings")
public class Listing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "seller_id")
    private User seller;

    @ManyToOne
    @JoinColumn(name = "book_id")
    private Book book;

    @Column(name = "price_vnd")
    private long priceVnd;

    @Column(name = "condition_grade")
    private String conditionGrade;

    private String note = "";

    private String status = "AVAILABLE";

    private String type = "SELL";

    private String title;

    private String author;

    private String isbn;

    private String originality = "ORIGINAL";

    @Column(name = "accept_cash", nullable = false)
    private boolean acceptCash = true;

    @Column(name = "accept_transfer", nullable = false)
    private boolean acceptTransfer = false;

    @Column(name = "campus_area")
    private String campusArea;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt = Instant.now().plus(java.time.Duration.ofDays(30));

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @Column(name = "created_at")
    private Instant createdAt = Instant.now();

    public Listing() {}

    public Listing(User seller, Book book, long priceVnd, String conditionGrade, String note) {
        this.seller = seller;
        this.book = book;
        this.priceVnd = priceVnd;
        this.conditionGrade = conditionGrade;
        this.note = note != null ? note : "";
    }

    public Long getId() { return id; }
    public User getSeller() { return seller; }
    public Book getBook() { return book; }
    public long getPriceVnd() { return priceVnd; }
    public String getConditionGrade() { return conditionGrade; }
    public String getNote() { return note; }
    public String getStatus() { return status; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public void setTitle(String title) { this.title = title; }
    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }
    public String getIsbn() { return isbn; }
    public void setIsbn(String isbn) { this.isbn = isbn; }
    public String getOriginality() { return originality; }
    public void setOriginality(String originality) { this.originality = originality; }
    public void setAcceptCash(boolean acceptCash) { this.acceptCash = acceptCash; }
    public void setAcceptTransfer(boolean acceptTransfer) { this.acceptTransfer = acceptTransfer; }
    public String getCampusArea() { return campusArea; }
    public void setCampusArea(String campusArea) { this.campusArea = campusArea; }
    public String getTitle() { return title != null ? title : (book != null ? book.getTitle() : null); }
    public boolean isAcceptCash() { return acceptCash; }
    public boolean isAcceptTransfer() { return acceptTransfer; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public void setPriceVnd(long priceVnd) { this.priceVnd = priceVnd; }
    public void setConditionGrade(String conditionGrade) { this.conditionGrade = conditionGrade; }
    public void setNote(String note) { this.note = note != null ? note : ""; }
    public void setStatus(String status) { this.status = status; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
