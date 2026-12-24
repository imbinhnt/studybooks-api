package studybooks.auth;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationToken, Long> {

    Optional<EmailVerificationToken> findFirstByUserOrderByCreatedAtDesc(User user);

    Optional<EmailVerificationToken> findFirstByUserAndUsedAtIsNullOrderByCreatedAtDesc(User user);

    long countByUserAndResendTrueAndCreatedAtAfter(User user, Instant since);

    @Modifying
    @Query("""
            update EmailVerificationToken t
            set t.usedAt = :usedAt
            where t.user = :user and t.usedAt is null
            """)
    int invalidateUnusedByUser(@Param("user") User user, @Param("usedAt") Instant usedAt);

    @Modifying
    @Query("""
            update EmailVerificationToken t
            set t.usedAt = :usedAt
            where t.otpHash = :otpHash and t.usedAt is null and t.expiresAt > :usedAt
            """)
    int consumeIfValid(@Param("otpHash") String otpHash, @Param("usedAt") Instant usedAt);
}
