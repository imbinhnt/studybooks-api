package studybooks.listing;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.auth.User;
import studybooks.common.ApiException;

/**
 * Tin tim sach (phia nhu cau, FR-SRCH-09): dang nhu cau theo mon, bang nhu cau
 * an danh nguong toi thieu 3, khop va thong bao hai chieu chong trung.
 * Khong lo danh tinh nguoi tim sach; lien he chi mo theo giao dich da duyet.
 */
@Service
public class WantService {

    public static final int DEMAND_THRESHOLD = 3;

    public record WantView(long id, String universityCode, String courseCode, String courseName,
                           String wantedType, Long maxPriceVnd, String minCondition, String note,
                           String status, Instant expiresAt, long matchingListings,
                           Long bookId, String bookTitle) {}

    public record DemandEntry(String universityCode, String courseCode, String courseName,
                              long seekers, String topBookTitle, long topBookSeekers) {}

    public record MatchListing(long listingId, String title, String type, long priceVnd) {}

    private final JdbcClient jdbc;

    public WantService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static String conditionRank(String grade) {
        return switch (grade == null ? "" : grade) {
            case "LIKE_NEW" -> "3";
            case "GOOD" -> "2";
            case "FAIR" -> "1";
            default -> "0";
        };
    }

    /** Dieu kien khop tin dang voi nhu cau w (alias w = book_wants, l = listings). */
    private static final String MATCH_SQL = """
             l.status = 'AVAILABLE' AND l.expires_at > now()
            AND EXISTS (SELECT 1 FROM listing_courses lc
                         WHERE lc.listing_id = l.id AND lc.course_id = w.course_id)
            AND (w.wanted_type = 'ANY' OR l.type = w.wanted_type)
            AND (w.max_price_vnd IS NULL OR l.type <> 'SELL' OR l.price_vnd <= w.max_price_vnd)
            AND (w.min_condition IS NULL
                 OR (CASE l.condition_grade WHEN 'LIKE_NEW' THEN 3 WHEN 'GOOD' THEN 2
                          WHEN 'FAIR' THEN 1 ELSE 0 END)
                    >= (CASE w.min_condition WHEN 'LIKE_NEW' THEN 3 WHEN 'GOOD' THEN 2
                             WHEN 'FAIR' THEN 1 ELSE 0 END))
            """;

    @Transactional
    public WantView create(User user, String universityCode, String courseCode, String wantedType,
                           Long maxPriceVnd, String minCondition, String note,
                           Long bookId, String bookTitle) {
        String type = wantedType == null || wantedType.isBlank() ? "ANY" : wantedType.trim().toUpperCase();
        if (!List.of("ANY", "SELL", "EXCHANGE", "GIFT").contains(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_WANTED_TYPE",
                    "Loại giao dịch mong muốn không hợp lệ");
        }
        if (minCondition != null && !minCondition.isBlank()
                && !List.of("LIKE_NEW", "GOOD", "FAIR").contains(minCondition)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CONDITION",
                    "Tình trạng sách tối thiểu không hợp lệ");
        }
        String cleanNote = note == null ? "" : note.trim();
        if (cleanNote.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NOTE_TOO_LONG",
                    "Ghi chú tối đa 500 ký tự");
        }
        ContactFilter.requireNoContact(cleanNote);
        Long courseId = resolveCourse(universityCode, courseCode);
        String cleanBookTitle = bookTitle == null ? null : bookTitle.trim();
        if (cleanBookTitle != null && cleanBookTitle.isEmpty()) cleanBookTitle = null;
        if (cleanBookTitle != null && cleanBookTitle.length() > 400) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BOOK_TITLE_TOO_LONG",
                    "Tên sách tối đa 400 ký tự");
        }
        if (cleanBookTitle != null) ContactFilter.requireNoContact(cleanBookTitle);
        if (bookId != null) {
            boolean inCourse = Boolean.TRUE.equals(jdbc.sql("""
                            SELECT EXISTS (SELECT 1 FROM course_books
                                            WHERE course_id = ? AND book_id = ?)
                            """).params(courseId, bookId).query(Boolean.class).single());
            if (!inCourse) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "BOOK_NOT_IN_COURSE",
                        "Sách chuẩn đã chọn không thuộc môn học này");
            }
            cleanBookTitle = null;
        }
        expireStale();
        Long existing = jdbc.sql("""
                        SELECT id FROM book_wants
                        WHERE user_id = ? AND course_id = ? AND wanted_type = ? AND status = 'OPEN'
                        """).params(user.getId(), courseId, type)
                .query(Long.class).optional().orElse(null);
        if (existing != null) {
            throw new ApiException(HttpStatus.CONFLICT, "WANT_ALREADY_EXISTS",
                    "Bạn đã có nhu cầu đang mở cho môn này. Nhu cầu cũ: #" + existing);
        }
        long wantId = jdbc.sql("""
                        INSERT INTO book_wants(user_id, course_id, wanted_type, max_price_vnd,
                                               min_condition, note, book_id, book_title)
                        VALUES (?,?,?,?,?,?,?,?) RETURNING id
                        """).params(user.getId(), courseId, type,
                        "SELL".equals(type) || "ANY".equals(type) ? maxPriceVnd : null,
                        minCondition == null || minCondition.isBlank() ? null : minCondition,
                        cleanNote, bookId, cleanBookTitle)
                .query(Long.class).single();
        notifyMatchingSellers(wantId, user.getId());
        notifyWanterOfExistingListings(wantId, user.getId());
        return view(wantId);
    }

    private Long resolveCourse(String universityCode, String courseCode) {
        if (courseCode == null || courseCode.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COURSE_REQUIRED",
                    "Vui lòng chọn môn học");
        }
        List<Long> matches;
        if (universityCode != null && !universityCode.isBlank()) {
            matches = jdbc.sql("""
                            SELECT c.id FROM courses c
                            JOIN faculties f ON f.id = c.faculty_id
                            JOIN universities u ON u.id = f.university_id
                            WHERE upper(u.code) = upper(?) AND upper(c.code) = upper(?)
                            """).params(universityCode.trim(), courseCode.trim())
                    .query(Long.class).list();
        } else {
            matches = jdbc.sql("SELECT id FROM courses WHERE upper(code) = upper(?)")
                    .param(courseCode.trim()).query(Long.class).list();
        }
        if (matches.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND",
                    "Không tìm thấy môn học");
        }
        if (matches.size() > 1) {
            throw new ApiException(HttpStatus.CONFLICT, "AMBIGUOUS_COURSE_CODE",
                    "Mã môn trùng giữa các trường, vui lòng chọn trường");
        }
        return matches.get(0);
    }

    @Transactional
    public List<WantView> myWants(User user) {
        expireStale();
        return jdbc.sql(wantSelect() + " WHERE w.user_id = ? ORDER BY w.created_at DESC, w.id DESC")
                .param(user.getId()).query(this::mapWant).list();
    }

    @Transactional
    public WantView withdraw(User user, long wantId) {
        int updated = jdbc.sql("""
                        UPDATE book_wants SET status = 'WITHDRAWN', updated_at = now()
                        WHERE id = ? AND user_id = ? AND status = 'OPEN'
                        """).params(wantId, user.getId()).update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "WANT_NOT_FOUND",
                    "Không tìm thấy nhu cầu đang mở của bạn");
        }
        return view(wantId);
    }

    @Transactional
    public WantView renew(User user, long wantId) {
        int updated = jdbc.sql("""
                        UPDATE book_wants SET status = 'OPEN',
                               expires_at = now() + interval '30 days', updated_at = now()
                        WHERE id = ? AND user_id = ? AND status IN ('OPEN','EXPIRED')
                        """).params(wantId, user.getId()).update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "WANT_NOT_FOUND",
                    "Không tìm thấy nhu cầu của bạn");
        }
        return view(wantId);
    }

    public List<MatchListing> matches(User user, long wantId) {
        Long owner = jdbc.sql("SELECT user_id FROM book_wants WHERE id = ?")
                .param(wantId).query(Long.class).optional().orElse(null);
        if (owner == null || !owner.equals(user.getId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "WANT_NOT_FOUND",
                    "Không tìm thấy nhu cầu của bạn");
        }
        return jdbc.sql("""
                        SELECT l.id, coalesce(l.title, '') AS title, l.type, l.price_vnd
                        FROM book_wants w JOIN listings l ON """ + MATCH_SQL + """
                        WHERE w.id = ? AND l.seller_id <> w.user_id
                        ORDER BY l.created_at DESC LIMIT 20
                        """).param(wantId)
                .query((rs, row) -> new MatchListing(rs.getLong("id"), rs.getString("title"),
                        rs.getString("type"), rs.getLong("price_vnd")))
                .list();
    }

    public record WantMatch(long wantId, String courseCode, String wantedType,
                            Long maxPriceVnd, String bookTitle, String minCondition,
                            String createdAt) {}

    /** Nhu cau dang mo khop mot tin cua chu tin, an danh nguoi tim. */
    public List<WantMatch> wantsForListing(User owner, long listingId) {
        expireStale();
        return jdbc.sql("""
                        SELECT w.id, c.code AS course_code, w.wanted_type, w.max_price_vnd,
                               coalesce(b.title, w.book_title) AS book_title,
                               w.min_condition, w.created_at::text AS created_at
                        FROM book_wants w
                        JOIN listings l ON """ + MATCH_SQL + """
                        JOIN courses c ON c.id = w.course_id
                        LEFT JOIN books b ON b.id = w.book_id
                        WHERE l.id = ? AND l.seller_id = ? AND w.status = 'OPEN'
                          AND w.expires_at > now() AND w.user_id <> l.seller_id
                          AND NOT EXISTS (SELECT 1 FROM orders o
                                           WHERE o.want_id = w.id AND o.listing_id = l.id
                                             AND o.proposal
                                             AND o.status IN ('REQUESTED','SUSPENDED','ACCEPTED',
                                               'AWAITING_PAYMENT','BUYER_REPORTED_PAID',
                                               'SELLER_CONFIRMED_RECEIVED','AWAITING_HANDOVER',
                                               'DISPUTED'))
                        ORDER BY w.created_at
                        """).params(listingId, owner.getId())
                .query((rs, row) -> new WantMatch(rs.getLong("id"), rs.getString("course_code"),
                        rs.getString("wanted_type"),
                        rs.getObject("max_price_vnd") == null ? null : rs.getLong("max_price_vnd"),
                        rs.getString("book_title"), rs.getString("min_condition"),
                        rs.getString("created_at")))
                .list();
    }

    /** Bang nhu cau an danh: chi mon dat nguong 3 nguoi khac nhau. */
    @Transactional
    public record CommunityStats(long availableListings, long completedTransactions,
                                 long seekers) {}

    /** Ba so lieu dau trang Cong dong, loai tai khoan kiem thu. */
    public CommunityStats communityStats() {
        expireStale();
        return jdbc.sql("""
                        SELECT
                          (SELECT COUNT(*) FROM listings l JOIN users u ON u.id = l.seller_id
                            WHERE l.status = 'AVAILABLE' AND l.expires_at > now()
                              AND u.email NOT LIKE '%kiemthu%' AND u.email NOT LIKE '%qa16%'
                              AND u.display_name NOT ILIKE '%kiem thu%'
                              AND u.display_name NOT ILIKE '%kiểm thử%') AS available_listings,
                          (SELECT COUNT(*) FROM orders o
                            JOIN users b ON b.id = o.buyer_id JOIN users s ON s.id = o.seller_id
                            WHERE o.status = 'COMPLETED'
                              AND b.email NOT LIKE '%kiemthu%' AND b.email NOT LIKE '%qa16%'
                              AND s.email NOT LIKE '%kiemthu%' AND s.email NOT LIKE '%qa16%')
                            AS completed_transactions,
                          (SELECT COUNT(DISTINCT w.user_id) FROM book_wants w
                            JOIN users u ON u.id = w.user_id
                            WHERE w.status = 'OPEN' AND w.expires_at > now()
                              AND u.email NOT LIKE '%kiemthu%' AND u.email NOT LIKE '%qa16%')
                            AS seekers
                        """)
                .query((rs, row) -> new CommunityStats(rs.getLong("available_listings"),
                        rs.getLong("completed_transactions"), rs.getLong("seekers")))
                .single();
    }

    public record PublicWant(long id, String universityCode, String courseCode,
                             String courseName, String bookTitle, String wantedType,
                             Long maxPriceVnd, String minCondition, Instant expiresAt,
                             boolean mine, boolean proposed) {}

    /** The nhu cau ca nhan an danh, chi sinh vien dang nhap xem. */
    public List<PublicWant> publicWants(User viewer, String courseCode, String query) {
        expireStale();
        String q = query == null ? "" : query.trim();
        return jdbc.sql("""
                        SELECT w.id, u.code AS university_code, c.code AS course_code,
                               c.name AS course_name,
                               coalesce(b.title, w.book_title) AS book_title,
                               w.wanted_type, w.max_price_vnd, w.min_condition, w.expires_at,
                               (w.user_id = ?) AS mine,
                               EXISTS (SELECT 1 FROM orders o
                                        WHERE o.want_id = w.id AND o.proposal
                                          AND o.seller_id = ?
                                          AND o.status IN ('REQUESTED','SUSPENDED')) AS proposed
                        FROM book_wants w
                        JOIN courses c ON c.id = w.course_id
                        JOIN faculties f ON f.id = c.faculty_id
                        JOIN universities u ON u.id = f.university_id
                        LEFT JOIN books b ON b.id = w.book_id
                        JOIN users wanter ON wanter.id = w.user_id
                        WHERE w.status = 'OPEN' AND w.expires_at > now()
                          AND wanter.email NOT LIKE '%kiemthu%'
                          AND wanter.email NOT LIKE '%qa16%'
                          AND (? = '' OR c.code = ?)
                          AND (? = '' OR unaccent(lower(c.code || ' ' || c.name || ' '
                                || coalesce(b.title, w.book_title, '')))
                                LIKE '%' || unaccent(lower(?)) || '%')
                        ORDER BY w.created_at DESC
                        LIMIT 60
                        """).params(viewer.getId(), viewer.getId(),
                        courseCode == null ? "" : courseCode, courseCode == null ? "" : courseCode,
                        q, q)
                .query((rs, row) -> new PublicWant(rs.getLong("id"),
                        rs.getString("university_code"), rs.getString("course_code"),
                        rs.getString("course_name"), rs.getString("book_title"),
                        rs.getString("wanted_type"),
                        rs.getObject("max_price_vnd") == null ? null : rs.getLong("max_price_vnd"),
                        rs.getString("min_condition"),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getBoolean("mine"), rs.getBoolean("proposed")))
                .list();
    }

    public List<DemandEntry> demandBoard() {
        return demandBoard(null);
    }

    public List<DemandEntry> demandBoard(String facultyName) {
        expireStale();
        return jdbc.sql("""
                        SELECT u.code AS university_code, c.code AS course_code, c.name AS course_name,
                               COUNT(DISTINCT w.user_id) AS seekers,
                               (SELECT coalesce(b2.title, w2.book_title)
                                  FROM book_wants w2 LEFT JOIN books b2 ON b2.id = w2.book_id
                                 WHERE w2.course_id = c.id AND w2.status = 'OPEN'
                                   AND w2.expires_at > now()
                                   AND coalesce(b2.title, w2.book_title) IS NOT NULL
                                 GROUP BY coalesce(b2.title, w2.book_title)
                                 ORDER BY COUNT(DISTINCT w2.user_id) DESC LIMIT 1) AS top_book_title,
                               (SELECT COALESCE(MAX(cnt), 0) FROM (
                                  SELECT COUNT(DISTINCT w3.user_id) AS cnt
                                    FROM book_wants w3
                                   WHERE w3.course_id = c.id AND w3.status = 'OPEN'
                                     AND w3.expires_at > now()
                                     AND (w3.book_id IS NOT NULL OR w3.book_title IS NOT NULL)
                                   GROUP BY coalesce(w3.book_id::text, w3.book_title)) t)
                                 AS top_book_seekers
                        FROM book_wants w
                        JOIN courses c ON c.id = w.course_id
                        JOIN faculties f ON f.id = c.faculty_id
                        JOIN universities u ON u.id = f.university_id
                        WHERE w.status = 'OPEN' AND w.expires_at > now()
                          AND (? = '' OR f.name = ?)
                        GROUP BY u.code, c.code, c.name, c.id
                        HAVING COUNT(DISTINCT w.user_id) >= ?
                        ORDER BY seekers DESC, c.code
                        """).params(facultyName == null ? "" : facultyName,
                        facultyName == null ? "" : facultyName, DEMAND_THRESHOLD)
                .query((rs, row) -> new DemandEntry(rs.getString("university_code"),
                        rs.getString("course_code"), rs.getString("course_name"),
                        rs.getLong("seekers"), rs.getString("top_book_title"),
                        rs.getLong("top_book_seekers")))
                .list();
    }

    /** Tin moi hoac gia han: thong bao nguoi dang tim sach khop, moi cap mot lan. */
    @Transactional
    public void onListingAvailable(Long listingId) {
        if (listingId == null) return;
        expireStale();
        List<Map<String, Object>> rows = jdbc.sql("""
                        SELECT w.id AS want_id, w.user_id AS wanter_id, l.seller_id,
                               c.code AS course_code,
                               (w.book_id IS NOT NULL AND l.book_id = w.book_id) AS exact_book,
                               coalesce(b.title, w.book_title) AS wanted_book
                        FROM book_wants w
                        JOIN listings l ON """ + MATCH_SQL + """
                        JOIN courses c ON c.id = w.course_id
                        LEFT JOIN books b ON b.id = w.book_id
                        WHERE l.id = ? AND w.status = 'OPEN' AND w.expires_at > now()
                          AND w.user_id <> l.seller_id
                        """).param(listingId)
                .query((rs, row) -> Map.<String, Object>of(
                        "want_id", rs.getLong("want_id"),
                        "wanter_id", rs.getLong("wanter_id"),
                        "course_code", rs.getString("course_code"),
                        "exact_book", rs.getBoolean("exact_book"),
                        "wanted_book", rs.getString("wanted_book") == null
                                ? "" : rs.getString("wanted_book")))
                .list();
        for (Map<String, Object> row : rows) {
            long wantId = ((Number) row.get("want_id")).longValue();
            long wanterId = ((Number) row.get("wanter_id")).longValue();
            int inserted = jdbc.sql("""
                            INSERT INTO want_matches(want_id, listing_id, direction)
                            VALUES (?, ?, 'WANTER') ON CONFLICT DO NOTHING
                            """).params(wantId, listingId).update();
            if (inserted > 0) {
                jdbc.sql("""
                                INSERT INTO notifications(recipient_id, type, order_id, listing_id, message)
                                VALUES (?, 'WANT_MATCH', NULL, ?, ?)
                                """).params(wanterId, listingId,
                                Boolean.TRUE.equals(row.get("exact_book"))
                                        ? "Có tin đúng sách “" + row.get("wanted_book")
                                                + "” bạn đang tìm cho môn " + row.get("course_code")
                                                + ". Mở tin để đặt theo luồng giao dịch thường."
                                        : "Có tin sách cùng môn " + row.get("course_code")
                                                + " khớp nhu cầu của bạn"
                                                + (String.valueOf(row.get("wanted_book")).isEmpty()
                                                        ? "" : " (khác sách chuẩn “"
                                                                + row.get("wanted_book") + "” bạn đã chọn)")
                                                + ". Mở tin để xem.")
                        .update();
            }
        }
    }

    /** Nhu cau moi khop tin co san: nguoi tim nhan thong bao, moi cap mot lan. */
    private void notifyWanterOfExistingListings(long wantId, long wanterId) {
        List<Map<String, Object>> rows = jdbc.sql("""
                        SELECT l.id AS listing_id, c.code AS course_code,
                               (w.book_id IS NOT NULL AND l.book_id = w.book_id) AS exact_book,
                               coalesce(b.title, w.book_title) AS wanted_book
                        FROM book_wants w
                        JOIN listings l ON """ + MATCH_SQL + """
                        JOIN courses c ON c.id = w.course_id
                        LEFT JOIN books b ON b.id = w.book_id
                        WHERE w.id = ? AND l.seller_id <> ?
                        """).params(wantId, wanterId)
                .query((rs, row) -> Map.<String, Object>of(
                        "listing_id", rs.getLong("listing_id"),
                        "course_code", rs.getString("course_code"),
                        "exact_book", rs.getBoolean("exact_book"),
                        "wanted_book", rs.getString("wanted_book") == null
                                ? "" : rs.getString("wanted_book")))
                .list();
        for (Map<String, Object> row : rows) {
            long listingId = ((Number) row.get("listing_id")).longValue();
            int inserted = jdbc.sql("""
                            INSERT INTO want_matches(want_id, listing_id, direction)
                            VALUES (?, ?, 'WANTER') ON CONFLICT DO NOTHING
                            """).params(wantId, listingId).update();
            if (inserted > 0) {
                jdbc.sql("""
                                INSERT INTO notifications(recipient_id, type, order_id, listing_id, message)
                                VALUES (?, 'WANT_MATCH', NULL, ?, ?)
                                """).params(wanterId, listingId,
                                Boolean.TRUE.equals(row.get("exact_book"))
                                        ? "Đã có sẵn tin đúng sách “" + row.get("wanted_book")
                                                + "” bạn đang tìm cho môn " + row.get("course_code")
                                                + ". Mở tin để đặt theo luồng giao dịch thường."
                                        : "Đã có sẵn tin sách cùng môn " + row.get("course_code")
                                                + " khớp nhu cầu của bạn"
                                                + (String.valueOf(row.get("wanted_book")).isEmpty()
                                                        ? "" : " (khác sách chuẩn “"
                                                                + row.get("wanted_book") + "” bạn đã chọn)")
                                                + ". Mở tin để xem.")
                        .update();
            }
        }
    }

    /** Nhu cau moi: thong bao chu tin khop, khong kem danh tinh nguoi tim. */
    private void notifyMatchingSellers(long wantId, long wanterId) {
        List<Map<String, Object>> rows = jdbc.sql("""
                        SELECT l.id AS listing_id, l.seller_id, c.code AS course_code
                        FROM book_wants w
                        JOIN listings l ON """ + MATCH_SQL + """
                        JOIN courses c ON c.id = w.course_id
                        WHERE w.id = ? AND l.seller_id <> ?
                        """).params(wantId, wanterId)
                .query((rs, row) -> Map.<String, Object>of(
                        "listing_id", rs.getLong("listing_id"),
                        "seller_id", rs.getLong("seller_id"),
                        "course_code", rs.getString("course_code")))
                .list();
        for (Map<String, Object> row : rows) {
            long listingId = ((Number) row.get("listing_id")).longValue();
            long sellerId = ((Number) row.get("seller_id")).longValue();
            int inserted = jdbc.sql("""
                            INSERT INTO want_matches(want_id, listing_id, direction)
                            VALUES (?, ?, 'SELLER') ON CONFLICT DO NOTHING
                            """).params(wantId, listingId).update();
            if (inserted > 0) {
                jdbc.sql("""
                                INSERT INTO notifications(recipient_id, type, order_id, listing_id, message)
                                VALUES (?, 'WANT_DEMAND', NULL, ?, ?)
                                """).params(sellerId, listingId,
                                "Có sinh viên đang tìm sách môn " + row.get("course_code")
                                        + " khớp tin của bạn.")
                        .update();
            }
        }
    }

    /** Don hoan tat dung mon: tu dong nhu cau cua hai phia cho mon do. */
    @Transactional
    public void onOrderCompleted(long orderId) {
        jdbc.sql("""
                        UPDATE book_wants w SET status = 'FULFILLED', updated_at = now()
                        FROM orders o
                        JOIN listing_courses lc ON lc.listing_id = o.listing_id
                        WHERE o.id = ? AND w.course_id = lc.course_id AND w.status = 'OPEN'
                          AND w.user_id IN (o.buyer_id, o.seller_id)
                        """).param(orderId).update();
    }

    private void expireStale() {
        jdbc.sql("""
                        UPDATE book_wants SET status = 'EXPIRED', updated_at = now()
                        WHERE status = 'OPEN' AND expires_at <= now()
                        """).update();
    }

    private String wantSelect() {
        return """
                SELECT w.id, u.code AS university_code, c.code AS course_code,
                       c.name AS course_name, w.wanted_type, w.max_price_vnd,
                       w.min_condition, w.note, w.status, w.expires_at,
                       w.book_id, coalesce(b.title, w.book_title) AS book_title,
                       (SELECT COUNT(*) FROM listings l WHERE """ + MATCH_SQL
                + " AND l.seller_id <> w.user_id) AS matching_listings"
                + " FROM book_wants w"
                + " JOIN courses c ON c.id = w.course_id"
                + " JOIN faculties f ON f.id = c.faculty_id"
                + " JOIN universities u ON u.id = f.university_id"
                + " LEFT JOIN books b ON b.id = w.book_id";
    }

    private WantView view(long wantId) {
        return jdbc.sql(wantSelect() + " WHERE w.id = ?").param(wantId)
                .query(this::mapWant).single();
    }

    private WantView mapWant(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new WantView(rs.getLong("id"), rs.getString("university_code"),
                rs.getString("course_code"), rs.getString("course_name"),
                rs.getString("wanted_type"),
                rs.getObject("max_price_vnd") == null ? null : rs.getLong("max_price_vnd"),
                rs.getString("min_condition"), rs.getString("note"), rs.getString("status"),
                rs.getTimestamp("expires_at").toInstant(), rs.getLong("matching_listings"),
                rs.getObject("book_id") == null ? null : rs.getLong("book_id"),
                rs.getString("book_title"));
    }
}
