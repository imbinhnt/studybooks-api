package studybooks.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.annotation.Import;
import studybooks.TestcontainersConfig;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class CatalogControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void facultiesReturnsPilotCatalog() throws Exception {
        mockMvc.perform(get("/api/v1/faculties"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code=='FIT')]").exists())
                .andExpect(jsonPath("$.data[0].universityCode").value("HCMUE"))
                .andExpect(jsonPath("$.data[?(@.code=='FIT')].courses.length()").value(40));
    }

    @Test
    void statsReturnsRealCounts() throws Exception {
        mockMvc.perform(get("/api/v1/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faculties").value(22))
                .andExpect(jsonPath("$.data.courses").value(1546))
                .andExpect(jsonPath("$.data.books").value(534));
    }

    @Test
    void facultySummaryReturnsAllFaculties() throws Exception {
        mockMvc.perform(get("/api/v1/faculties/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(22))
                .andExpect(jsonPath("$.data[?(@.code=='FIT')].courseCount").value(40));
    }

    @Test
    void coursesOfFacultyReturnsOnlyThatFaculty() throws Exception {
        mockMvc.perform(get("/api/v1/faculties/ANH/courses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(59))
                .andExpect(jsonPath("$.data[?(@.code=='ANH001')].bookCount").value(1));
    }

    @Test
    void coursesOfUnknownFacultyReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/faculties/XXX/courses"))
                .andExpect(status().isNotFound());
    }
}
