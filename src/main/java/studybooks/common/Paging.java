package studybooks.common;

import java.util.List;
import java.util.Map;

/**
 * Phan trang offset cho danh sach nho cua tai khoan: co tong so va nhay trang,
 * gioi han kich thuoc trang, thu tu on dinh do truy van goc bao dam.
 */
public final class Paging {

    public static final int DEFAULT_SIZE = 5;
    public static final int MAX_SIZE = 50;

    private Paging() {}

    public static int safePage(int page) {
        return Math.max(0, page);
    }

    public static int safeSize(int size) {
        return Math.min(MAX_SIZE, Math.max(1, size));
    }

    public static <T> List<T> slice(List<T> all, int page, int size) {
        int from = Math.min(all.size(), safePage(page) * safeSize(size));
        int to = Math.min(all.size(), from + safeSize(size));
        return all.subList(from, to);
    }

    public static Map<String, Object> meta(int total, int page, int size) {
        int safeSize = safeSize(size);
        return Map.of("total", total, "page", safePage(page), "size", safeSize,
                "totalPages", total == 0 ? 0 : (total + safeSize - 1) / safeSize);
    }
}
