package studybooks.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import studybooks.catalog.entity.University;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String email;

    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "display_name")
    private String displayName;

    @JsonIgnore
    @Column(name = "contact_text")
    private String contactText;

    @ManyToOne
    @JoinColumn(name = "university_id")
    private University university;

    @Column(name = "email_verified")
    private boolean emailVerified;

    private String role = "USER";

    public User() {}

    public User(String email, String passwordHash, String displayName, University university, boolean emailVerified) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.displayName = displayName;
        this.university = university;
        this.emailVerified = emailVerified;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getContactText() { return contactText; }
    public void setContactText(String contactText) { this.contactText = contactText; }
    public University getUniversity() { return university; }
    public boolean isEmailVerified() { return emailVerified; }
    public String getRole() { return role; }
}
