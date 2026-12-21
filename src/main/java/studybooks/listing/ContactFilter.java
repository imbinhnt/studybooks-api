package studybooks.listing;

import java.text.Normalizer;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import studybooks.common.ApiException;

/**
 * Chặn thông tin liên hệ trong mô tả tin: liên hệ chỉ mở riêng theo giao dịch đã duyệt.
 * Bắt số điện thoại Việt Nam (kể cả chèn dấu chấm, khoảng trắng, gạch ngang,
 * hoặc viết chữ "không" thay số 0 đầu), email và tên miền mạng xã hội phổ biến.
 * Mã môn, năm, số trang, giá tiền không khớp các mẫu này.
 */
public final class ContactFilter {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\d)(?:\\+84|84|0)(?:[\\s.\\-]?\\d){9,10}(?!\\d)");
    private static final Pattern PHONE_KHONG = Pattern.compile(
            "\\bkhong(?:[\\s.\\-]?\\d){9,10}(?!\\d)");
    private static final List<String> SOCIAL_DOMAINS = List.of(
            "facebook.com", "fb.com", "m.me", "messenger.com",
            "zalo.me", "t.me", "telegram.me", "instagram.com");

    private ContactFilter() {}

    public static void requireNoContact(String note) {
        if (note == null || note.isBlank()) {
            return;
        }
        String plain = stripAccents(note.toLowerCase());
        String compact = plain.replaceAll("\\s+", "");
        boolean found = EMAIL.matcher(plain).find()
                || PHONE.matcher(plain).find()
                || PHONE_KHONG.matcher(plain).find()
                || SOCIAL_DOMAINS.stream().anyMatch(compact::contains);
        if (found) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONTACT_IN_DESCRIPTION",
                    "Mô tả tin chứa thông tin liên hệ (số điện thoại, email hoặc liên kết mạng xã hội). "
                            + "Hãy xóa thông tin này; liên hệ sẽ được chia sẻ riêng khi giao dịch được duyệt.");
        }
    }

    private static String stripAccents(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd');
    }
}
