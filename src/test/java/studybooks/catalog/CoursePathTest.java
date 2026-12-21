package studybooks.catalog;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@Transactional
@Sql("/search-universities.sql")
class CoursePathTest {

    @Autowired MockMvc mvc;

    @Test
    void sameCourseCodeAtTwoUniversitiesReturnsEachUniversityCourse() throws Exception {
        mvc.perform(get("/api/v1/universities/hcmue/courses/COMP1018"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Cơ sở dữ liệu"))
                .andExpect(jsonPath("$.data.universityCode").value("HCMUE"))
                .andExpect(jsonPath("$.data.typicalSemester").value(3));
        mvc.perform(get("/api/v1/universities/truongx/courses/COMP1018"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Cơ sở dữ liệu X"))
                .andExpect(jsonPath("$.data.universityCode").value("TRUONGX"));
    }

    @Test
    void wrongUniversityOrCourseReturnsClearNotFound() throws Exception {
        mvc.perform(get("/api/v1/universities/khongco/courses/COMP1018"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COURSE_NOT_FOUND"));
        mvc.perform(get("/api/v1/universities/hcmue/courses/KHONGCO123"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COURSE_NOT_FOUND"));
    }

    @Test
    void legacyCodeOnlyPathReportsAmbiguityInsteadOfGuessing() throws Exception {
        mvc.perform(get("/api/v1/courses/COMP1018"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("AMBIGUOUS_COURSE_CODE"));
    }

    @Test
    void listingsDoNotLeakBetweenUniversities() throws Exception {
        mvc.perform(get("/api/v1/universities/hcmue/courses/COMP1018/listings"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"title\":\"S1\"")))
                .andExpect(content().string(not(containsString("\"title\":\"S3\""))));
        mvc.perform(get("/api/v1/universities/truongx/courses/COMP1018/listings"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"title\":\"S3\"")))
                .andExpect(content().string(not(containsString("\"title\":\"S1\""))));
    }

    @Test
    void searchCardCarriesTypicalSemester() throws Exception {
        mvc.perform(get("/api/v1/search").param("q", "kiem thu 02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.title == 'S1')].courseTypicalSemester",
                        org.hamcrest.Matchers.hasItem(3)));
    }
}
