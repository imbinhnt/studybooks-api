package studybooks.search;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@Transactional
@Sql("/search-universities.sql")
class UniversitySearchTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    private MockHttpServletRequestBuilder search() {
        return get("/api/v1/search").param("q", "kiem thu 02");
    }

    @ParameterizedTest
    @NullAndEmptySource
    void omittedOrEmptyUniversityIncludesBothSchools(String university) throws Exception {
        var request = search();
        if (university != null) request.param("university", university);
        mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].title", containsInAnyOrder("S1", "S2", "S3", "S4")))
                .andExpect(jsonPath("$.data[*].universityCode", containsInAnyOrder("HCMUE", "HCMUE", "HCMUE", "TRUONGX")));
    }

    @Test
    void hcmueExcludesS3DespiteItsHcmueSeller() throws Exception {
        mockMvc.perform(search().param("university", " hCmUe ").param("sort", "price_asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].title", containsInAnyOrder("S1", "S2", "S4")))
                // Tin tặng không có giá bán nên xếp cuối khi sắp theo giá (Task 13).
                .andExpect(jsonPath("$.data[2].title").value("S4"))
                .andExpect(jsonPath("$.data[2].originality").value("PHOTO"))
                .andExpect(jsonPath("$.data[2].universityName").value("Trường Đại học Sư phạm TP.HCM"));
    }

    @Test
    void sharedCourseCodeMatchesOnlyTheSelectedUniversityAndGrade() throws Exception {
        mockMvc.perform(search().param("course", "COMP1018").param("grade", "GOOD").param("university", "HCMUE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].title").value("S1"));
        mockMvc.perform(search().param("course", "COMP1018").param("grade", "GOOD").param("university", "truongx"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].title").value("S3"))
                .andExpect(jsonPath("$.data[0].universityCode").value("TRUONGX"))
                .andExpect(jsonPath("$.data[0].universityName").value("Trường X"));
    }

    @Test
    void emptySearchRecordsDemandForTheRightCourseOrLeavesAmbiguousCourseUnset() throws Exception {
        for (String school : new String[]{"TRUONGX", ""}) {
            mockMvc.perform(search().param("course", "COMP1018").param("grade", "WORN").param("university", school))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.length()").value(0));
        }
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM search_demands d JOIN courses c ON c.id = d.course_id
                WHERE d.keyword_normalized = 'kiem thu 02' AND c.slug = 'truong-x-comp1018'
                """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM search_demands WHERE keyword_normalized = 'kiem thu 02' AND course_id IS NULL
                """, Integer.class));
    }
}
