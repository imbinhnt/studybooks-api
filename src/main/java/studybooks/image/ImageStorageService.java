package studybooks.image;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import studybooks.common.ApiException;

/**
 * Luu file anh o thu muc local ngoai co so du lieu, tach theo loai
 * listings/handovers/reviews. Kiem dinh dang theo noi dung file (magic bytes),
 * giai ma va ma hoa lai de xoa EXIF/vi tri, doi ten ngau nhien.
 */
@Service
public class ImageStorageService {

    public static final long MAX_BYTES = 5L * 1024 * 1024;

    public record StoredImage(String filename, long fileSize, String contentType) {}

    private final Path root;

    public ImageStorageService(@Value("${studybooks.uploads.dir:uploads}") String dir) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    public StoredImage store(String kind, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_REQUIRED", "Chưa chọn ảnh");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE",
                    "Mỗi ảnh tối đa 5 MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_UNREADABLE", "Không đọc được file ảnh");
        }
        String format = sniffFormat(bytes);
        if (format == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_FORMAT",
                    "Chỉ nhận ảnh JPEG hoặc PNG thật");
        }
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            image = null;
        }
        if (image == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_FORMAT",
                    "File không phải ảnh JPEG hoặc PNG hợp lệ");
        }
        String extension = "jpeg".equals(format) ? "jpg" : "png";
        String filename = UUID.randomUUID() + "." + extension;
        Path target = resolve(kind, filename);
        try {
            Files.createDirectories(target.getParent());
            // Ma hoa lai tu diem anh: EXIF, vi tri va metadata goc bi loai bo.
            if (!ImageIO.write(image, format, target.toFile())) {
                throw new IOException("no writer");
            }
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "IMAGE_STORE_FAILED",
                    "Không lưu được ảnh");
        }
        try {
            return new StoredImage(filename, Files.size(target),
                    "jpeg".equals(format) ? "image/jpeg" : "image/png");
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "IMAGE_STORE_FAILED",
                    "Không lưu được ảnh");
        }
    }

    public Path resolve(String kind, String filename) {
        if (filename == null || filename.contains("/") || filename.contains("\\")
                || filename.contains("..")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_PATH", "Đường dẫn ảnh không hợp lệ");
        }
        Path dir = root.resolve(kind).normalize();
        Path target = dir.resolve(filename).normalize();
        if (!target.startsWith(dir)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE_PATH", "Đường dẫn ảnh không hợp lệ");
        }
        return target;
    }

    public void delete(String kind, String filename) {
        try {
            Files.deleteIfExists(resolve(kind, filename));
        } catch (IOException ignored) {
            // Metadata da xoa; file mo coi se duoc don khi sao luu/kiem tra dinh ky.
        }
    }

    private String sniffFormat(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "jpeg";
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && (b[4] & 0xFF) == 0x0D && (b[5] & 0xFF) == 0x0A
                && (b[6] & 0xFF) == 0x1A && (b[7] & 0xFF) == 0x0A) {
            return "png";
        }
        return null;
    }
}
