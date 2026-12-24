package studybooks.listing;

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
class ListingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private EmailService emailService;

    private String registerAndToken(String email) throws Exception {
        return AuthTestSupport.registerAndVerify(mockMvc, objectMapper, emailService, email);
    }

    private long firstBookIdOfComp1015() throws Exception {
        String response = mockMvc.perform(get("/api/v1/courses/COMP1015/books"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).path("data").get(0).path("id").asLong();
    }

    private String listingBody(long bookId, long price, boolean fullChecklist) {
        String items = fullChecklist
                ? """
                  [{"itemCode":"cover","valueCode":"good"},{"itemCode":"spine","valueCode":"good"},
                   {"itemCode":"pages","valueCode":"clean"},{"itemCode":"handwriting","valueCode":"none"}]
                  """
                : """
                  [{"itemCode":"cover","valueCode":"good"}]
                  """;
        return """
                {"bookId":%d,"priceVnd":%d,"conditionGrade":"GOOD","note":"Sách giữ kỹ","conditionItems":%s}
                """.formatted(bookId, price, items);
    }

    @Test
    void createListingRequiresAuthentication() throws Exception {
        long bookId = firstBookIdOfComp1015();
        mockMvc.perform(post("/api/v1/listings").contentType(MediaType.APPLICATION_JSON)
                        .content(listingBody(bookId, 150000, true)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unverifiedUserCannotCreateListing() throws Exception {
        long bookId = firstBookIdOfComp1015();
        var user = AuthTestSupport.registerUnverified(mockMvc, objectMapper, emailService,
                "unverified-listing@student.hcmue.edu.vn");
        mockMvc.perform(post("/api/v1/listings")
                        .header("Authorization", "Bearer " + user.path("accessToken").asText())
                        .contentType(MediaType.APPLICATION_JSON).content(listingBody(bookId, 150000, true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("EMAIL_NOT_VERIFIED"));
    }

    @Test
    void sellerCreatesListingAndSeesIt() throws Exception {
        String token = registerAndToken("ban01@student.hcmue.edu.vn");
        long bookId = firstBookIdOfComp1015();
        mockMvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(listingBody(bookId, 150000, true)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.priceVnd").value(150000))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));
        mockMvc.perform(get("/api/v1/me/listings").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        mockMvc.perform(get("/api/v1/courses/COMP1015/listings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].sellerEmailVerified").value(true));
    }

    @Test
    void invalidPriceAndChecklistAreRejected() throws Exception {
        String token = registerAndToken("ban02@student.hcmue.edu.vn");
        long bookId = firstBookIdOfComp1015();
        mockMvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(listingBody(bookId, -1000, true)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(listingBody(bookId, 150000, false)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("MISSING_CONDITION_ITEMS"));
    }
}
