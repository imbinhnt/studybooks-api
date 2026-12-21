package studybooks.listing;

import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import studybooks.common.ApiException;

/**
 * Chặn thông tin liên hệ trong mô tả tin: liên hệ chỉ mở riêng theo giao dịch đã duyệt.
 *
 * <p>Chuẩn hoá trước khi so khớp (bỏ dấu, bỏ khoảng trắng, quy đổi chữ số viết
 * thành chữ) để bắt các cách qua mặt thường gặp: số điện thoại chèn dấu chấm,
 * khoảng trắng, gạch ngang, ngoặc quanh +84, viết "không chín không một…",
 * trộn chữ và số, email chèn khoảng trắng quanh @ và dấu chấm, tên miền hoặc
 * tên mạng xã hội (fb, facebook, zalo…). Mã môn, năm, số trang, giá tiền và
 * ISBN không khớp các mẫu này.
 */
public final class ContactFilter {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\d)(?:\\+84|84|0)(?:[\\s.\\-]?\\d){9,10}(?!\\d)");
    private static final Pattern PHONE_KHONG = Pattern.compile(
            "\\bkhong(?:[\\s.\\-]?\\d){9,10}(?!\\d)");
    private static final Pattern SOCIAL_WORD = Pattern.compile(
            "\\b(fb|facebook|zalo|messenger|telegram|instagram)\\b");
    private static final List<String> SOCIAL_DOMAINS = List.of(
            "facebook.com", "fb.com", "m.me", "messenger.com",
            "zalo.me", "t.me", "telegram.me", "instagram.com");
    private static final Map<String, Character> DIGIT_WORDS = Map.of(
            "khong", '0', "mot", '1', "hai", '2', "ba", '3', "bon", '4',
            "nam", '5', "sau", '6', "bay", '7', "tam", '8', "chin", '9');

    private ContactFilter() {}

    public static void requireNoContact(String note) {
        if (note == null || note.isBlank()) {
            return;
        }
        String plain = stripAccents(note.toLowerCase());
        // "gmail chấm com" -> "gmail.com" trước khi bỏ khoảng trắng để bắt email viết lách.
        String compact = plain.replaceAll("\\bcham\\b", ".").replaceAll("\\s+", "");
        boolean found = EMAIL.matcher(plain).find()
                || EMAIL.matcher(compact).find()
                || PHONE.matcher(plain).find()
                || PHONE_KHONG.matcher(plain).find()
                || SOCIAL_WORD.matcher(plain).find()
                || SOCIAL_DOMAINS.stream().anyMatch(compact::contains)
                || hasPhoneDigitRun(plain);
        if (found) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONTACT_IN_DESCRIPTION",
                    "Mô tả tin chứa thông tin liên hệ (số điện thoại, email hoặc liên kết mạng xã hội). "
                            + "Hãy xóa thông tin này; liên hệ sẽ được chia sẻ riêng khi giao dịch được duyệt.");
        }
    }

    /**
     * Quy đổi dãy token chữ số viết thành chữ và token số liên tiếp thành một
     * dãy chữ số, rồi nhận diện số điện thoại: bắt đầu bằng 0 đủ 10 số, bắt đầu
     * bằng 84 đủ 11 số (kể cả "(+84) 901 234 567"), hoặc dãy có chữ số viết
     * thành chữ dài từ 9 số. ISBN, năm kèm số trang, giá tiền không khớp vì
     * không bắt đầu bằng 0/84 và không chứa chữ số viết thành chữ đủ dài.
     */
    private static boolean hasPhoneDigitRun(String plain) {
        StringBuilder run = new StringBuilder();
        boolean runHasWord = false;
        for (String token : plain.split("[^a-z0-9]+")) {
            Character digitWord = DIGIT_WORDS.get(token);
            if (digitWord != null) {
                run.append(digitWord);
                runHasWord = true;
            } else if (!token.isEmpty() && token.chars().allMatch(Character::isDigit)) {
                run.append(token);
            } else {
                if (isPhoneRun(run, runHasWord)) {
                    return true;
                }
                run.setLength(0);
                runHasWord = false;
            }
        }
        return isPhoneRun(run, runHasWord);
    }

    private static boolean isPhoneRun(StringBuilder run, boolean runHasWord) {
        String digits = run.toString();
        return (digits.length() >= 10 && digits.startsWith("0"))
                || (digits.length() >= 11 && digits.startsWith("84"))
                || (runHasWord && digits.length() >= 9);
    }

    private static String stripAccents(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd');
    }
}
