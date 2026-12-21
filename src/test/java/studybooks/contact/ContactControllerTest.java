package studybooks.contact;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import studybooks.TestcontainersConfig;
import studybooks.auth.JwtService;
import studybooks.auth.User;
import studybooks.catalog.repository.CourseRepository;
import studybooks.listing.Listing;
import studybooks.listing.ListingCourse;
import studybooks.order.OrderStatus;
import studybooks.order.entity.Order;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
@Transactional
class ContactControllerTest {

    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwt;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private CourseRepository courses;

    private User buyer;
    private User seller;
    private Order order;

    private User user(String name) {
        User user = new User(name + "@hcmue.edu.vn", "test", name, null, false);
        user.setContactText("private-" + name);
        em.persist(user);
        return user;
    }

    @BeforeEach
    void setup() {
        buyer = user("contact-buyer");
        seller = user("contact-seller");
        Listing listing = new Listing(seller, null, 80000, "GOOD", "");
        listing.setTitle("ContactTestBook");
        em.persist(listing);
        em.persist(new ListingCourse(listing, courses.findByCode("COMP1018").orElseThrow()));
        order = new Order(listing, buyer, listing.getPriceVnd(), Instant.now().plusSeconds(3600), null);
        em.persist(order);
    }

    private String bearer(User user) {
        return "Bearer " + jwt.createAccessToken(user);
    }

    private ResultActions partner(User viewer) throws Exception {
        return mvc.perform(get("/api/v1/orders/{id}/contact", order.getId())
                .header("Authorization", bearer(viewer)));
    }

    private List<Long> viewers() {
        return jdbc.queryForList("""
                SELECT actor_id FROM audit_log
                WHERE entity_type = 'ORDER_CONTACT' AND entity_id = ? ORDER BY id
                """, Long.class, order.getId());
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"ACCEPTED", "AWAITING_PAYMENT", "BUYER_REPORTED_PAID",
            "SELLER_CONFIRMED_RECEIVED", "AWAITING_HANDOVER"})
    void participantsOnlyReceiveEachOthersContactAndEachViewIsAudited(OrderStatus state) throws Exception {
        order.setStatus(state);
        em.flush();
        em.clear();
        partner(buyer).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.data.contactText").value(seller.getContactText()))
                .andExpect(content().string(not(containsString(buyer.getContactText()))));
        partner(seller).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contactText").value(buyer.getContactText()))
                .andExpect(content().string(not(containsString(seller.getContactText()))));
        assertEquals(List.of(buyer.getId(), seller.getId()), viewers());
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM audit_log WHERE entity_type='ORDER_CONTACT'
                AND entity_id=? AND reason LIKE '%private-%'
                """, Integer.class, order.getId()));
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"REQUESTED", "SUSPENDED", "REJECTED", "EXPIRED",
            "COMPLETED", "CANCELLED", "DISPUTED"})
    void neitherParticipantCanReadOutsideTheApprovedStates(OrderStatus state) throws Exception {
        order.setStatus(state);
        em.flush();
        em.clear();
        for (User viewer : List.of(buyer, seller)) {
            partner(viewer).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("CONTACT_NOT_AVAILABLE"))
                    .andExpect(jsonPath("$.data").doesNotHaveJsonPath())
                    .andExpect(content().string(not(containsString("private-"))));
        }
        assertEquals(List.of(), viewers());
    }

    @Test
    void outsiderAndAnonymousRequestsCannotReadOrModifyContacts() throws Exception {
        order.setStatus(OrderStatus.AWAITING_HANDOVER);
        partner(user("contact-outsider")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("NOT_ORDER_PARTICIPANT"))
                .andExpect(content().string(not(containsString("private-"))));
        mvc.perform(get("/api/v1/orders/{id}/contact", order.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.message").value("Vui lòng đăng nhập"));
        mvc.perform(get("/api/v1/me/contact")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/me/contact").contentType(MediaType.APPLICATION_JSON)
                .content("{\"contactText\":\"abc\"}")).andExpect(status().isUnauthorized());
        assertEquals(List.of(), viewers());
    }

    @Test
    void updateOnlyAffectsCurrentUserAndClearingRemovesContactForThePartner() throws Exception {
        order.setStatus(OrderStatus.AWAITING_HANDOVER);
        mvc.perform(put("/api/v1/me/contact").header("Authorization", bearer(buyer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contactText\":\"  Zalo mới  \",\"userId\":" + seller.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contactText").value("Zalo mới"));
        em.flush();
        em.clear();
        mvc.perform(get("/api/v1/me/contact").header("Authorization", bearer(buyer)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.data.contactText").value("Zalo mới"));
        partner(seller).andExpect(status().isOk()).andExpect(jsonPath("$.data.contactText").value("Zalo mới"));
        partner(buyer).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contactText").value(seller.getContactText()));
        mvc.perform(put("/api/v1/me/contact").header("Authorization", bearer(buyer))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"contactText\":\"  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contactText").value(nullValue()));
        em.flush();
        em.clear();
        partner(seller).andExpect(status().isOk()).andExpect(jsonPath("$.data.contactText").value(nullValue()));
        assertEquals(List.of(seller.getId(), buyer.getId()), viewers());
    }

    @Test
    void invalidContactIsRejected() throws Exception {
        for (String json : List.of("{}", "{\"contactText\":\"" + "a".repeat(256) + "\"}")) {
            mvc.perform(put("/api/v1/me/contact").header("Authorization", bearer(buyer))
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
        }
    }

    @Test
    void publicListingsAndGeneralAccountResponsesOmitContacts() throws Exception {
        em.flush();
        for (String path : List.of("/api/v1/search?q=ContactTestBook", "/api/v1/courses/COMP1018/listings")) {
            mvc.perform(get(path)).andExpect(status().isOk())
                    .andExpect(content().string(containsString("ContactTestBook")))
                    .andExpect(content().string(not(containsString("private-"))))
                    .andExpect(jsonPath("$..contactText").doesNotHaveJsonPath());
        }
        order.setStatus(OrderStatus.AWAITING_HANDOVER);
        for (String path : List.of("/api/v1/me", "/api/v1/me/orders", "/api/v1/me/sales")) {
            mvc.perform(get(path).header("Authorization", bearer(path.endsWith("sales") ? seller : buyer)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("private-"))))
                    .andExpect(jsonPath("$..contactText").doesNotHaveJsonPath());
        }
    }
}
