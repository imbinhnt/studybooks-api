package studybooks.image;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import studybooks.TestcontainersConfig;

@SpringBootTest(properties = "studybooks.uploads.dir=/tmp/studybooks-test-uploads")
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class ImageControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    private String register(String email) throws Exception {
        String body = "{\"email\":\"%s\",\"password\":\"matkhau123\",\"displayName\":\"Nguoi Dung\"}"
                .formatted(email);
        String response = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("data").path("accessToken").asText();
    }

    private MockMultipartFile png(String name) throws Exception {
        BufferedImage image = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return new MockMultipartFile("files", name, "image/png", out.toByteArray());
    }

    private long[] listingAndOrder(String seller, String buyer, boolean accept) throws Exception {
        String books = mvc.perform(get("/api/v1/courses/COMP1015/books"))
                .andReturn().getResponse().getContentAsString();
        long bookId = json.readTree(books).path("data").get(0).path("id").asLong();
        String listingBody = ("{\"bookId\":%d,\"priceVnd\":90000,\"conditionGrade\":\"GOOD\",\"note\":\"\","
                + "\"conditionItems\":[{\"itemCode\":\"cover\",\"valueCode\":\"good\"},"
                + "{\"itemCode\":\"spine\",\"valueCode\":\"good\"},{\"itemCode\":\"pages\",\"valueCode\":\"clean\"},"
                + "{\"itemCode\":\"handwriting\",\"valueCode\":\"none\"}]}").formatted(bookId);
        String listing = mvc.perform(post("/api/v1/listings").header("Authorization", "Bearer " + seller)
                        .contentType(MediaType.APPLICATION_JSON).content(listingBody))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long listingId = json.readTree(listing).path("data").path("id").asLong();
        String order = mvc.perform(post("/api/v1/orders").header("Authorization", "Bearer " + buyer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"listingId\":" + listingId + ",\"paymentMethod\":\"CASH\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long orderId = json.readTree(order).path("data").path("id").asLong();
        if (accept) {
            mvc.perform(post("/api/v1/orders/" + orderId + "/accept")
                            .header("Authorization", "Bearer " + seller)
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isOk());
        }
        return new long[]{listingId, orderId};
    }

    @Test
    void listingImagesUploadLimitFormatAndOwnership() throws Exception {
        String seller = register("img-seller@student.hcmue.edu.vn");
        String buyer = register("img-buyer@student.hcmue.edu.vn");
        long listingId = listingAndOrder(seller, buyer, false)[0];

        String uploaded = mvc.perform(multipart("/api/v1/me/listings/" + listingId + "/images")
                        .file(png("a.png")).file(png("b.png"))
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        long firstId = json.readTree(uploaded).path("data").get(0).path("id").asLong();
        long secondId = json.readTree(uploaded).path("data").get(1).path("id").asLong();
        String coverUrl = json.readTree(uploaded).path("data").get(0).path("url").asText();

        // Anh bia phuc vu cong khai, chi tiet tin co danh sach anh.
        mvc.perform(get(coverUrl)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/listings/" + listingId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.images.length()").value(2));

        // Sap xep lai: anh thu hai len lam bia.
        mvc.perform(put("/api/v1/me/listings/" + listingId + "/images/order")
                        .header("Authorization", "Bearer " + seller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"imageIds\":[" + secondId + "," + firstId + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(secondId));

        // Nguoi ngoai khong tai/xoa duoc anh cua nguoi khac.
        mvc.perform(multipart("/api/v1/me/listings/" + listingId + "/images")
                        .file(png("c.png")).header("Authorization", "Bearer " + buyer))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/me/listings/" + listingId + "/images/" + firstId)
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isForbidden());

        // Dinh dang sai theo noi dung file bi tu choi du ten la .png.
        mvc.perform(multipart("/api/v1/me/listings/" + listingId + "/images")
                        .file(new MockMultipartFile("files", "fake.png", "image/png",
                                "khong phai anh".getBytes()))
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_IMAGE_FORMAT"));

        // Vuot 5 anh bi chan.
        mvc.perform(multipart("/api/v1/me/listings/" + listingId + "/images")
                        .file(png("1.png")).file(png("2.png")).file(png("3.png")).file(png("4.png"))
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("TOO_MANY_IMAGES"));

        // Chu tin xoa duoc anh.
        mvc.perform(delete("/api/v1/me/listings/" + listingId + "/images/" + firstId)
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void handoverAndRatingImagesPermissionsAndLimits() throws Exception {
        String seller = register("img-seller2@student.hcmue.edu.vn");
        String buyer = register("img-buyer2@student.hcmue.edu.vn");
        String outsider = register("img-outsider@student.hcmue.edu.vn");
        long orderId = listingAndOrder(seller, buyer, true)[1];

        // Hai phia dinh anh ban giao; nguoi ngoai khong dinh/xem duoc.
        String sellerImages = mvc.perform(multipart("/api/v1/orders/" + orderId + "/handover-images")
                        .file(png("giao.png")).header("Authorization", "Bearer " + seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].side").value("SELLER"))
                .andReturn().getResponse().getContentAsString();
        long imageId = json.readTree(sellerImages).path("data").get(0).path("id").asLong();
        mvc.perform(multipart("/api/v1/orders/" + orderId + "/handover-images")
                        .file(png("nhan.png")).header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(multipart("/api/v1/orders/" + orderId + "/handover-images")
                        .file(png("x.png")).header("Authorization", "Bearer " + outsider))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/orders/" + orderId + "/handover-images")
                        .header("Authorization", "Bearer " + outsider))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/orders/" + orderId + "/handover-images/" + imageId + "/file")
                        .header("Authorization", "Bearer " + outsider))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/orders/" + orderId + "/handover-images/" + imageId + "/file")
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk());

        // Vuot 3 anh moi phia bi chan.
        mvc.perform(multipart("/api/v1/orders/" + orderId + "/handover-images")
                        .file(png("1.png")).file(png("2.png")).file(png("3.png"))
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("TOO_MANY_IMAGES"));

        // Hoan tat don, danh gia kem anh; nguoi chua danh gia khong dinh duoc.
        mvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + seller)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/orders/" + orderId + "/confirm-handover")
                        .header("Authorization", "Bearer " + buyer)).andExpect(status().isOk());
        mvc.perform(multipart("/api/v1/orders/" + orderId + "/rating/images")
                        .file(png("r.png")).header("Authorization", "Bearer " + outsider))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/orders/" + orderId + "/rating")
                        .header("Authorization", "Bearer " + buyer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stars\":5,\"comment\":\"Sach dep\"}"))
                .andExpect(status().isCreated());
        mvc.perform(multipart("/api/v1/orders/" + orderId + "/rating/images")
                        .file(png("r1.png")).file(png("r2.png"))
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(multipart("/api/v1/orders/" + orderId + "/rating/images")
                        .file(png("r3.png")).file(png("r4.png"))
                        .header("Authorization", "Bearer " + buyer))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("TOO_MANY_IMAGES"));
    }

    @Test
    void oversizedImageReturns413Not401() throws Exception {
        String seller = register("img-big@student.hcmue.edu.vn");
        String buyer = register("img-big-buyer@student.hcmue.edu.vn");
        long[] ids = listingAndOrder(seller, buyer, false);
        byte[] big = new byte[6 * 1024 * 1024];
        System.arraycopy(png("big.png").getBytes(), 0, big, 0, png("big.png").getBytes().length);
        MockMultipartFile bigFile = new MockMultipartFile("files", "big.png", "image/png", big);
        mvc.perform(multipart("/api/v1/me/listings/" + ids[0] + "/images")
                        .file(bigFile)
                        .header("Authorization", "Bearer " + seller))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.error.code").value("FILE_TOO_LARGE"));
    }
}
