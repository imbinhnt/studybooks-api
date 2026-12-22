package studybooks.listing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public final class ListingDtos {

    private ListingDtos() {}

    public record ConditionItem(String itemCode, String valueCode) {}

    public record ConditionItemRequest(@NotBlank String itemCode, @NotBlank String valueCode) {}

    /**
     * Tao tin theo FR-LIST-02: sach chuan trong danh muc (bookId) la tuy chon;
     * khong co sach chuan thi nhap ten sach tu do va gan mon truc tiep (courseIds).
     */
    public record CreateListingRequest(
            Long bookId,
            String type,
            String title,
            String author,
            String isbn,
            List<String> courseCodes,
            long priceVnd,
            @NotBlank String conditionGrade,
            String originality,
            Boolean acceptCash,
            Boolean acceptTransfer,
            String campusArea,
            String note,
            @NotNull List<ConditionItemRequest> conditionItems) {}

    public record BookView(Long id, String title, String author, String publisher, Integer editionYear, String isbn, String verificationStatus) {}

    public record ListingView(Long id, BookView book, String type, String title, String author, String isbn,
                              long priceVnd, String conditionGrade, String originality,
                              boolean acceptCash, boolean acceptTransfer, String campusArea,
                              String note, String status, String sellerName, boolean sellerEmailVerified,
                              List<String> courseCodes, List<ConditionItem> conditionItems, String createdAt,
                              String expiresAt, List<ImageView> images) {}

    public record ImageView(long id, String url, int sortOrder, boolean illustration) {}

    public record ReviewView(long id, int stars, String comment, String raterName,
                             String createdAt, List<String> imageUrls,
                             String bookTitle, String listingType, String role) {}

    /** Chi so niem tin tinh tu du lieu that; ti le hoan tat ghi ro mau so. */
    public record TrustStats(String joinedAt, long completedTransactions,
                             long acceptedOrders, Double completionRate,
                             long activeSell, long activeExchange, long activeGift,
                             java.util.Map<Integer, Long> ratingDistribution,
                             long reviewsTotal) {}

    /** Sửa tin của mình: không đổi loại tin, học phần hay sách danh mục. */
    public record UpdateListingRequest(
            long priceVnd,
            @NotBlank String conditionGrade,
            Boolean acceptCash,
            Boolean acceptTransfer,
            String campusArea,
            String note,
            @NotNull List<ConditionItemRequest> conditionItems) {}

    /** Chủ tin công khai: không email, không liên hệ. Điểm null khi chưa có đánh giá. */
    public record SellerSummary(Long id, String displayName, String universityCode, String universityName,
                                Double ratingAverage, long ratingCount, boolean trusted) {}

    public record CourseSummary(String code, String name, Integer typicalSemester,
                                String universityCode, String universityName) {}

    public record ListingDetailView(Long id, String type, String title, String author, String isbn,
                                    long priceVnd, String conditionGrade, String originality,
                                    boolean acceptCash, boolean acceptTransfer, String campusArea,
                                    String note, String status, List<CourseSummary> courses,
                                    List<ConditionItem> conditionItems, SellerSummary seller,
                                    String createdAt, List<ImageView> images,
                                    List<ReviewView> sellerReviews) {}

    public record ListingCardView(Long id, String type, String title, String author, long priceVnd,
                                  String conditionGrade, String originality, List<String> courseCodes,
                                  String createdAt, String coverImageUrl,
                                  boolean coverIsIllustration) {}

    public record SellerProfileView(SellerSummary seller, List<ListingCardView> listings,
                                    List<ReviewView> reviews, TrustStats trust) {}
}
