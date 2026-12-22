package studybooks.search;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import studybooks.search.dto.SearchItem;

@Repository
public class SearchRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public SearchRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Một trang kết quả kèm tổng số tin khớp bộ lọc (trước khi cắt trang). */
    public record SearchPage(List<SearchItem> items, long total) {}

    public SearchPage search(String query, String university, String course, String grade, String type,
                             String orderBy, int limit, int offset) {
        String sql = """
                SELECT *, count(*) OVER () AS total_count FROM (
                    SELECT l.id AS listing_id, b.id AS book_id,
                           COALESCE(l.title, b.title) AS title,
                           COALESCE(l.author, b.author) AS author,
                           b.edition_year,
                           c.code AS course_code, c.name AS course_name, c.typical_semester AS course_typical_semester,
                           uni.code AS university_code, uni.name AS university_name,
                           l.price_vnd, l.condition_grade, l.type, l.originality,
                           CASE
                               WHEN :q <> '' AND lower(c.code) = lower(:q) THEN 'COURSE_CODE'
                               WHEN :q <> '' AND c.name_unaccented LIKE '%' || lower(unaccent(:q)) || '%' THEN 'COURSE_NAME'
                               WHEN :q <> '' AND COALESCE(b.title_unaccented, lower(unaccent(COALESCE(l.title, '')))) LIKE '%' || lower(unaccent(:q)) || '%' THEN 'TITLE'
                               WHEN :q <> '' AND COALESCE(b.author_unaccented, lower(unaccent(COALESCE(l.author, '')))) LIKE '%' || lower(unaccent(:q)) || '%' THEN 'AUTHOR'
                               ELSE 'COURSE'
                           END AS match_reason,
                           u.id AS seller_id, u.display_name AS seller_name, u.email_verified, l.created_at,
                           rating.avg_stars AS seller_rating_average, rating.cnt AS seller_rating_count,
                           cover.path AS cover_path, cover.is_illustration AS cover_illustration, trust.trusted AS seller_trusted,
                           ROW_NUMBER() OVER (PARTITION BY l.id
                               ORDER BY (lower(c.code) = lower(:q)) DESC, c.code, c.id) AS rn
                    FROM listings l
                    LEFT JOIN books b ON b.id = l.book_id
                    JOIN listing_courses lc ON lc.listing_id = l.id
                    JOIN courses c ON c.id = lc.course_id
                    JOIN faculties f ON f.id = c.faculty_id
                    JOIN universities uni ON uni.id = f.university_id
                    JOIN users u ON u.id = l.seller_id
                    LEFT JOIN LATERAL (
                        SELECT avg(stars)::float8 AS avg_stars, count(*) AS cnt
                        FROM ratings WHERE ratee_id = u.id AND hidden_at IS NULL
                    ) rating ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT path, is_illustration FROM listing_images
                        WHERE listing_id = l.id ORDER BY sort_order, id LIMIT 1
                    ) cover ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT (
                          (SELECT COALESCE(SUM(LEAST(cnt, 2)), 0) FROM (
                             SELECT COUNT(*) AS cnt FROM orders o
                             WHERE o.status = 'COMPLETED'
                               AND (o.buyer_id = u.id OR o.seller_id = u.id)
                             GROUP BY CASE WHEN o.buyer_id = u.id THEN o.seller_id ELSE o.buyer_id END) t) >= 5
                          AND rating.cnt >= 3 AND rating.avg_stars >= 4.5
                          AND (SELECT COUNT(*) FILTER (WHERE status NOT IN ('REQUESTED','SUSPENDED','REJECTED'))
                                 FROM orders o WHERE o.buyer_id = u.id OR o.seller_id = u.id) > 0
                          AND (SELECT COUNT(*) FILTER (WHERE status = 'COMPLETED')
                                 FROM orders o WHERE o.buyer_id = u.id OR o.seller_id = u.id)::float8
                              / (SELECT COUNT(*) FILTER (WHERE status NOT IN ('REQUESTED','SUSPENDED','REJECTED'))
                                   FROM orders o WHERE o.buyer_id = u.id OR o.seller_id = u.id) >= 0.70
                          AND NOT EXISTS (SELECT 1 FROM orders o WHERE o.status = 'DISPUTED'
                                            AND (o.buyer_id = u.id OR o.seller_id = u.id))
                        ) AS trusted
                    ) trust ON TRUE
                    WHERE l.status = 'AVAILABLE' AND l.expires_at > now()
                      AND (:q = '' OR COALESCE(b.title_unaccented, lower(unaccent(COALESCE(l.title, '')))) LIKE '%' || lower(unaccent(:q)) || '%'
                           OR COALESCE(b.author_unaccented, lower(unaccent(COALESCE(l.author, '')))) LIKE '%' || lower(unaccent(:q)) || '%'
                           OR c.name_unaccented LIKE '%' || lower(unaccent(:q)) || '%'
                           OR lower(c.code) = lower(:q))
                      AND (:university = '' OR lower(uni.code) = lower(:university))
                      AND (:course = '' OR c.code = :course)
                      AND (:grade = '' OR l.condition_grade = :grade)
                      AND (:type = '' OR l.type = :type)
                ) ranked
                WHERE rn = 1
                ORDER BY
                """ + " " + orderBy + " " + """
                LIMIT :size OFFSET :offset
                """;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("q", query)
                .addValue("university", university)
                .addValue("course", course)
                .addValue("grade", grade)
                .addValue("type", type)
                .addValue("size", limit)
                .addValue("offset", offset);
        AtomicLong total = new AtomicLong();
        List<SearchItem> items = jdbc.query(sql, params, (rs, row) -> {
            total.set(rs.getLong("total_count"));
            return new SearchItem(
                rs.getLong("listing_id"), (Long) rs.getObject("book_id"), rs.getString("title"), rs.getString("author"),
                (Integer) rs.getObject("edition_year"), rs.getString("course_code"), rs.getString("course_name"),
                rs.getString("university_code"), rs.getString("university_name"),
                rs.getLong("price_vnd"), rs.getString("condition_grade"), rs.getString("type"),
                rs.getString("originality"), rs.getString("match_reason"), rs.getLong("seller_id"), rs.getString("seller_name"),
                rs.getBoolean("email_verified"), rs.getTimestamp("created_at").toInstant().toString(),
                (Double) rs.getObject("seller_rating_average"), rs.getLong("seller_rating_count"),
                (Integer) rs.getObject("course_typical_semester"),
                rs.getString("cover_path") == null ? null : "/api/v1/images/listings/" + rs.getString("cover_path"),
                rs.getBoolean("cover_illustration"), rs.getBoolean("seller_trusted"));
        });
        return new SearchPage(items, total.get());
    }
}
