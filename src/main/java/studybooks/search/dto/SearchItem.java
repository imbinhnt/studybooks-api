package studybooks.search.dto;

public record SearchItem(Long listingId, Long bookId, String title, String author, Integer editionYear,
                         String courseCode, String courseName, String universityCode, String universityName,
                         long priceVnd, String conditionGrade,
                         String type, String originality, String matchReason,
                         Long sellerId, String sellerName, boolean sellerEmailVerified, String createdAt,
                         Double sellerRatingAverage, long sellerRatingCount, Integer courseTypicalSemester,
                         String coverImageUrl, boolean coverIsIllustration, boolean sellerTrusted) {}
