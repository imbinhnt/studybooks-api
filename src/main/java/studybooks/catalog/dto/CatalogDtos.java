package studybooks.catalog.dto;

import java.util.List;

public final class CatalogDtos {

    private CatalogDtos() {}

    public record CourseView(String code, String name, String slug, int credits,
                             Integer typicalSemester, String courseType, long bookCount, long listingCount) {}

    public record FacultyView(String code, String name, String slug, String universityCode,
                              String universityName, List<CourseView> courses) {}

    public record CourseDetailView(String code, String name, String slug, int credits,
                                   Integer typicalSemester, String courseType,
                                   String facultyCode, String facultyName,
                                   String universityCode, String universityName,
                                   long bookCount, long listingCount) {}

    public record FacultySummaryView(String code, String name, String slug,
                                     String universityCode, String universityName,
                                     long courseCount, long listingCount) {}

    public record StatsView(long universities, long faculties, long courses, long books) {}
}
