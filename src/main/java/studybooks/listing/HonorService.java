package studybooks.listing;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Huy hieu thanh vien uy tin va bang vinh danh cong dong.
 * Dieu kien cong khai, tinh tu du lieu that; giao dich lap lai voi cung mot doi tac
 * chi tinh toi da 2 lan de chong gian lan. Huy hieu khong doi thu tu tim kiem mac dinh
 * va khong ban vi tri hien thi.
 */
@Service
public class HonorService {

    public static final int MIN_CAPPED_COMPLETED = 5;
    public static final int PARTNER_CAP = 2;
    public static final double MIN_RATING_AVERAGE = 4.5;
    public static final int MIN_RATINGS = 3;
    public static final double MIN_COMPLETION_RATE = 0.70;

    private final JdbcClient jdbc;

    public HonorService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Criteria(int minCappedCompleted, int partnerCap, double minRatingAverage,
                           int minRatings, double minCompletionRate, boolean noOpenDispute) {}

    public record HonorEntry(long userId, String displayName, String facultyName,
                             long cappedCompleted, long completed, Double ratingAverage,
                             long ratingCount, Double completionRate, long cappedGifts) {}

    public record HonorBoard(String semester, String semesterLabel, Criteria criteria,
                             List<String> faculties, List<HonorEntry> trusted,
                             List<HonorEntry> givers) {}

    public Criteria criteria() {
        return new Criteria(MIN_CAPPED_COMPLETED, PARTNER_CAP, MIN_RATING_AVERAGE,
                MIN_RATINGS, MIN_COMPLETION_RATE, true);
    }

    /** Huy hieu uy tin cua mot thanh vien theo dieu kien cong khai. */
    @Transactional(readOnly = true)
    public boolean isTrusted(Long userId) {
        Map<String, Object> row = jdbc.sql("""
                        SELECT
                          (SELECT COALESCE(SUM(LEAST(cnt, :cap)), 0) FROM (
                             SELECT COUNT(*) AS cnt FROM orders
                             WHERE status = 'COMPLETED' AND (buyer_id = :id OR seller_id = :id)
                             GROUP BY CASE WHEN buyer_id = :id THEN seller_id ELSE buyer_id END) t)
                            AS capped_completed,
                          (SELECT AVG(stars)::float8 FROM ratings
                            WHERE ratee_id = :id AND hidden_at IS NULL) AS rating_avg,
                          (SELECT COUNT(*) FROM ratings
                            WHERE ratee_id = :id AND hidden_at IS NULL) AS rating_count,
                          (SELECT COUNT(*) FILTER (WHERE status = 'COMPLETED') FROM orders
                            WHERE buyer_id = :id OR seller_id = :id) AS completed,
                          (SELECT COUNT(*) FILTER (WHERE status NOT IN ('REQUESTED','SUSPENDED','REJECTED'))
                            FROM orders WHERE buyer_id = :id OR seller_id = :id) AS accepted,
                          (SELECT COUNT(*) FROM orders WHERE status = 'DISPUTED'
                            AND (buyer_id = :id OR seller_id = :id)) AS open_disputes
                        """)
                .param("id", userId).param("cap", PARTNER_CAP)
                .query().singleRow();
        return meetsCriteria(row);
    }

    private boolean meetsCriteria(Map<String, Object> row) {
        long capped = ((Number) row.get("capped_completed")).longValue();
        Double avg = (Double) row.get("rating_avg");
        long ratingCount = ((Number) row.get("rating_count")).longValue();
        long completed = ((Number) row.get("completed")).longValue();
        long accepted = ((Number) row.get("accepted")).longValue();
        long disputes = ((Number) row.get("open_disputes")).longValue();
        return capped >= MIN_CAPPED_COMPLETED
                && avg != null && avg >= MIN_RATING_AVERAGE
                && ratingCount >= MIN_RATINGS
                && accepted > 0 && (double) completed / accepted >= MIN_COMPLETION_RATE
                && disputes == 0;
    }

    /** Hoc ky hien tai theo nam hoc: HK1 thang 9-1, HK2 thang 2-6, HK3 thang 7-8. */
    public static String currentSemester() {
        LocalDate now = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        int month = now.getMonthValue();
        if (month >= 9) return now.getYear() + "-1";
        if (month == 1) return (now.getYear() - 1) + "-1";
        if (month <= 6) return (now.getYear() - 1) + "-2";
        return (now.getYear() - 1) + "-3";
    }

    private static Instant[] semesterRange(String semester) {
        String[] parts = semester.split("-");
        int year = Integer.parseInt(parts[0]);
        int term = Integer.parseInt(parts[1]);
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        LocalDate start;
        LocalDate end;
        if (term == 1) {
            start = LocalDate.of(year, 9, 1);
            end = LocalDate.of(year + 1, 2, 1);
        } else if (term == 2) {
            start = LocalDate.of(year + 1, 2, 1);
            end = LocalDate.of(year + 1, 7, 1);
        } else {
            start = LocalDate.of(year + 1, 7, 1);
            end = LocalDate.of(year + 1, 9, 1);
        }
        return new Instant[]{start.atStartOfDay(zone).toInstant(),
                end.atStartOfDay(zone).toInstant()};
    }

    @Transactional(readOnly = true)
    public HonorBoard board(String semester, String faculty) {
        String sem = semester == null || semester.isBlank() ? currentSemester() : semester.trim();
        Instant[] range;
        try {
            range = semesterRange(sem);
        } catch (RuntimeException ex) {
            sem = currentSemester();
            range = semesterRange(sem);
        }
        List<String> faculties = jdbc.sql("SELECT name FROM faculties ORDER BY name")
                .query(String.class).list();
        List<Object[]> entries = jdbc.sql("""
                        SELECT u.id, u.display_name,
                          (SELECT f.name FROM listings l
                             JOIN listing_courses lc ON lc.listing_id = l.id
                             JOIN courses c ON c.id = lc.course_id
                             JOIN faculties f ON f.id = c.faculty_id
                            WHERE l.seller_id = u.id
                            GROUP BY f.name ORDER BY COUNT(*) DESC, f.name LIMIT 1) AS faculty_name,
                          (SELECT COALESCE(SUM(LEAST(cnt, :cap)), 0) FROM (
                             SELECT COUNT(*) AS cnt FROM orders o
                             WHERE o.status = 'COMPLETED'
                               AND (o.buyer_id = u.id OR o.seller_id = u.id)
                               AND COALESCE((SELECT MIN(a.created_at) FROM audit_log a
                                              WHERE a.entity_type = 'ORDER' AND a.entity_id = o.id
                                                AND a.to_status = 'COMPLETED'), o.created_at)
                                   >= :from AND COALESCE((SELECT MIN(a.created_at) FROM audit_log a
                                              WHERE a.entity_type = 'ORDER' AND a.entity_id = o.id
                                                AND a.to_status = 'COMPLETED'), o.created_at) < :to
                             GROUP BY CASE WHEN o.buyer_id = u.id THEN o.seller_id ELSE o.buyer_id END) t)
                            AS capped_completed_semester,
                          (SELECT COALESCE(SUM(LEAST(cnt, :cap)), 0) FROM (
                             SELECT COUNT(*) AS cnt FROM orders o
                             WHERE o.status = 'COMPLETED' AND (o.buyer_id = u.id OR o.seller_id = u.id)
                             GROUP BY CASE WHEN o.buyer_id = u.id THEN o.seller_id ELSE o.buyer_id END) t)
                            AS capped_completed,
                          (SELECT COUNT(*) FROM orders o WHERE o.status = 'COMPLETED'
                             AND (o.buyer_id = u.id OR o.seller_id = u.id)) AS completed,
                          (SELECT AVG(stars)::float8 FROM ratings
                            WHERE ratee_id = u.id AND hidden_at IS NULL) AS rating_avg,
                          (SELECT COUNT(*) FROM ratings
                            WHERE ratee_id = u.id AND hidden_at IS NULL) AS rating_count,
                          (SELECT COUNT(*) FILTER (WHERE status NOT IN ('REQUESTED','SUSPENDED','REJECTED'))
                            FROM orders o WHERE o.buyer_id = u.id OR o.seller_id = u.id) AS accepted,
                          (SELECT COUNT(*) FROM orders o WHERE o.status = 'DISPUTED'
                             AND (o.buyer_id = u.id OR o.seller_id = u.id)) AS open_disputes,
                          (SELECT COALESCE(SUM(LEAST(cnt, :cap)), 0) FROM (
                             SELECT COUNT(*) AS cnt FROM orders o
                               JOIN listings l ON l.id = o.listing_id
                             WHERE o.status = 'COMPLETED' AND o.seller_id = u.id AND l.type = 'GIFT'
                               AND COALESCE((SELECT MIN(a.created_at) FROM audit_log a
                                              WHERE a.entity_type = 'ORDER' AND a.entity_id = o.id
                                                AND a.to_status = 'COMPLETED'), o.created_at)
                                   >= :from AND COALESCE((SELECT MIN(a.created_at) FROM audit_log a
                                              WHERE a.entity_type = 'ORDER' AND a.entity_id = o.id
                                                AND a.to_status = 'COMPLETED'), o.created_at) < :to
                             GROUP BY o.buyer_id) t) AS capped_gifts
                        FROM users u
                        WHERE u.role = 'USER' AND u.anonymized_at IS NULL
                          AND u.display_name NOT ILIKE '%QA16%'
                          AND u.display_name NOT ILIKE '%kiem thu%'
                          AND u.display_name NOT ILIKE '%kiểm thử%'
                          AND u.email NOT ILIKE '%qa16%'
                          AND u.email NOT ILIKE '%test%'
                        """)
                .param("cap", PARTNER_CAP)
                .param("from", java.sql.Timestamp.from(range[0]))
                .param("to", java.sql.Timestamp.from(range[1]))
                .query((rs, row) -> {
                    long completed = rs.getLong("completed");
                    long accepted = rs.getLong("accepted");
                    return new Object[]{
                            new HonorEntry(rs.getLong("id"), rs.getString("display_name"),
                                    rs.getString("faculty_name"),
                                    rs.getLong("capped_completed_semester"), completed,
                                    rs.getObject("rating_avg") == null ? null : rs.getDouble("rating_avg"),
                                    rs.getLong("rating_count"),
                                    accepted > 0 ? (double) completed / accepted : null,
                                    rs.getLong("capped_gifts")),
                            rs.getLong("capped_completed"),
                            rs.getLong("open_disputes")};
                }).list().stream()
                .filter(pair -> faculty == null || faculty.isBlank()
                        || faculty.equals(((HonorEntry) pair[0]).facultyName()))
                .toList();

        List<HonorEntry> trusted = entries.stream()
                .filter(pair -> {
                    HonorEntry e = (HonorEntry) pair[0];
                    return e.cappedCompleted() >= MIN_CAPPED_COMPLETED
                            && e.ratingAverage() != null && e.ratingAverage() >= MIN_RATING_AVERAGE
                            && e.ratingCount() >= MIN_RATINGS
                            && e.completionRate() != null && e.completionRate() >= MIN_COMPLETION_RATE
                            && (Long) pair[2] == 0;
                })
                .map(pair -> (HonorEntry) pair[0])
                .sorted((a, b) -> {
                    int byCapped = Long.compare(b.cappedCompleted(), a.cappedCompleted());
                    if (byCapped != 0) return byCapped;
                    return Double.compare(
                            b.ratingAverage() == null ? 0 : b.ratingAverage(),
                            a.ratingAverage() == null ? 0 : a.ratingAverage());
                })
                .limit(20)
                .toList();
        List<HonorEntry> givers = entries.stream()
                .map(pair -> (HonorEntry) pair[0])
                .filter(e -> e.cappedGifts() > 0)
                .sorted((a, b) -> Long.compare(b.cappedGifts(), a.cappedGifts()))
                .limit(20)
                .toList();
        String[] parts = sem.split("-");
        String label = "Học kỳ " + parts[1] + " năm học " + parts[0] + "-"
                + (Integer.parseInt(parts[0]) + 1);
        return new HonorBoard(sem, label, criteria(), faculties, trusted, givers);
    }
}
