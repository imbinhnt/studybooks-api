package studybooks.search.dto;

public record SearchItem(Long listingId, Long bookId, String title, String author, Integer editionYear,
                         String courseCode, String courseName, long priceVnd, String conditionGrade,
                         String type, String originality, String matchReason,
                         String sellerName, boolean sellerEmailVerified, String createdAt) {}
