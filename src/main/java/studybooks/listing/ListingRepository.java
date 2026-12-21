package studybooks.listing;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import studybooks.auth.User;

public interface ListingRepository extends JpaRepository<Listing, Long> {

    List<Listing> findBySellerOrderByCreatedAtDesc(User seller);

    List<Listing> findByBookIdInAndStatusOrderByCreatedAtDesc(List<Long> bookIds, String status);

    /** Giữ trạng thái cả hai tin ổn định đến khi đơn được lưu, tránh ẩn tin đồng thời. */
    @Query(value = "SELECT id FROM listings WHERE id IN (:id, :offeredId) ORDER BY id FOR SHARE", nativeQuery = true)
    List<Long> lockForRequest(@Param("id") Long id, @Param("offeredId") Long offeredId);

    /** Khoa tin nguyen tu khi chap nhan yeu cau: chi mot giao dich giu mot cuon sach (FR-ORD-02). */
    @Modifying
    @Query("UPDATE Listing l SET l.status = 'IN_TRANSACTION' WHERE l.id = :id AND l.status = 'AVAILABLE'")
    int claimForOrder(@Param("id") Long id);

    @Modifying
    @Query("UPDATE Listing l SET l.status = 'AVAILABLE' WHERE l.id = :id AND l.status = 'IN_TRANSACTION'")
    int releaseFromOrder(@Param("id") Long id);

    @Modifying
    @Query("UPDATE Listing l SET l.status = 'COMPLETED' WHERE l.id = :id AND l.status = 'IN_TRANSACTION'")
    int markCompleted(@Param("id") Long id);

    @Query("SELECT lc.course.id, COUNT(l) FROM Listing l JOIN ListingCourse lc ON lc.listing = l WHERE l.status = 'AVAILABLE' GROUP BY lc.course.id")
    List<Object[]> countActivePerCourse();
}
