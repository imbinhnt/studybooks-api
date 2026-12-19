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
                              List<String> courseCodes, List<ConditionItem> conditionItems, String createdAt) {}
}
