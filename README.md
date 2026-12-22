# StudyBooks API

Backend của StudyBooks — website C2C trao đổi và mua bán giáo trình, sách cũ cho sinh viên
theo đúng môn học và ấn bản. Đề tài 12, học phần Thương mại điện tử (COMP1084),
thí điểm tại Khoa CNTT HCMUE.

## Công nghệ

- Java 21, Spring Boot 3.4 (Web, Data JPA, Security, Validation, Actuator)
- PostgreSQL 17, Flyway (quản lý schema)
- Maven

## Chạy môi trường phát triển

```bash
# 1. Cơ sở dữ liệu
docker compose up -d

# 2. Backend (cổng 8080)
mvn spring-boot:run
```

Kiểm tra sức khỏe: http://localhost:8080/actuator/health
Frontend tương ứng: [studybooks-web](https://github.com/imbinhnt/studybooks-web).

## Quy ước commit

Commit theo Conventional Commits:
`feat:`, `fix:`, `docs:`, `style:`, `refactor:`, `test:`, `chore:` — mô tả ngắn gọn, rõ ràng.
Mọi commit đều được duyệt trước khi push.

## Ảnh và sao lưu local

File ảnh lưu ngoài cơ sở dữ liệu trong thư mục `uploads/` (đổi bằng biến
`UPLOADS_DIR`), tách theo loại: `uploads/listings/`, `uploads/handovers/`,
`uploads/reviews/`. PostgreSQL chỉ lưu metadata (đường dẫn, thứ tự, kích
thước, định dạng, thời điểm, người tải) ở các bảng `listing_images`,
`handover_images`, `rating_images`.

Sao lưu phải gồm cả hai phần cùng thời điểm: dump PostgreSQL và thư mục
`uploads/`. Khôi phục chỉ một phần sẽ làm metadata trỏ tới file không tồn tại
hoặc file mồ côi không có metadata.

Ảnh bìa mẫu cho dữ liệu demo tạo bằng `tools/seed_demo_covers.py`, ghi rõ là
ảnh minh họa và chạy lại không nhân đôi.
