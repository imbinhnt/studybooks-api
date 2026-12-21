package studybooks.contact;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ContactController {

    public record UpdateContactRequest(
            @NotNull(message = "Gửi chuỗi trống để xóa liên hệ")
            @Size(max = 255, message = "Kênh liên hệ tối đa 255 ký tự")
            @Pattern(regexp = "[^\\x00]*", message = "Kênh liên hệ chứa ký tự không hợp lệ")
            String contactText) {}

    public record ContactView(String contactText) {}

    private final ContactService contacts;

    public ContactController(ContactService contacts) {
        this.contacts = contacts;
    }

    @GetMapping("/me/contact")
    public ResponseEntity<Map<String, ContactView>> mine(@AuthenticationPrincipal Long userId) {
        return response(contacts.mine(userId));
    }

    @PutMapping("/me/contact")
    public ResponseEntity<Map<String, ContactView>> update(@AuthenticationPrincipal Long userId,
                                                         @Valid @RequestBody UpdateContactRequest request) {
        return response(contacts.update(userId, request.contactText()));
    }

    @GetMapping("/orders/{id}/contact")
    public ResponseEntity<Map<String, ContactView>> partner(@AuthenticationPrincipal Long userId, @PathVariable Long id) {
        return response(contacts.partner(userId, id));
    }

    private ResponseEntity<Map<String, ContactView>> response(String contactText) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("data", new ContactView(contactText)));
    }
}
