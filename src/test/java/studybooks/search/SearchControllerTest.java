package studybooks.search;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import studybooks.TestcontainersConfig;
import studybooks.auth.AuthTestSupport;
import studybooks.auth.EmailService;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class SearchControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private EmailService emailService;

    private void createListing(String email, String courseCode, long price) throws Exception {
        String token = AuthTestSupport.registerAndVerify(mockMvc, objectMapper, emailService, email);
        String books = mockMvc.perform(get("/api/v1/courses/" + courseCode + "/books"))
                .andReturn().getResponse().getContentAsString();
        long bookId = objectMapper.readTree(books).path("data").get(0).path("id").asLong();
        String body = """
                {"bookId":%d,"priceVnd":%d,"conditionGrade":"GOOD","note":"","conditionItems":[
                 {"itemCode":"cover","valueCode":"good"},{"itemCode":"spine","valueCode":"good"},
                 {"itemCode":"pages","valueCode":"clean"},{"itemCode":"handwriting","valueCode":"none"}]}
                """.formatted(bookId, price);
        mockMvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void unaccentedQueryMatchesVietnameseTitle() throws Exception {
        createListing("tim01@student.hcmue.edu.vn", "COMP1018", 120000);
        mockMvc.perform(get("/api/v1/search").param("q", "co so du lieu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].courseCode").value("COMP1018"));
    }

    @Test
    void filterByCourseAndSortByPrice() throws Exception {
        createListing("tim02@student.hcmue.edu.vn", "COMP1015", 200000);
        createListing("tim03@student.hcmue.edu.vn", "COMP1015", 100000);
        mockMvc.perform(get("/api/v1/search").param("course", "COMP1015").param("sort", "price_asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].priceVnd").value(100000));
    }

    @Test
    void noMatchReturnsEmpty() throws Exception {
        mockMvc.perform(get("/api/v1/search").param("q", "khongtontai123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }
}
