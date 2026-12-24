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

JWT secret được cấu hình qua `JWT_SECRET` (tối thiểu 32 byte); profile `dev`/`test` có secret dự phòng chỉ dành cho local và kiểm thử. Khi triển khai, đặt `SPRING_PROFILES_ACTIVE=prod` và cung cấp `JWT_SECRET` riêng. Danh sách CORS cấu hình qua `CORS_ALLOWED_ORIGINS`, phân tách bằng dấu phẩy; mặc định chỉ cho phép `http://localhost:3000`.

Xác minh chỉ chấp nhận email `@student.hcmue.edu.vn`, dùng OTP 6 chữ số, chỉ lưu SHA-256 hash và hết hạn sau 60 giây. SMTP lấy cấu hình từ `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASS`, `MAIL_FROM` và `APP_FRONTEND_URL`; mẫu trong `.env.example` dùng `smtp.office365.com:587` với STARTTLS và placeholder an toàn. Mặc định OTP và link không được ghi vào log. Chỉ khi profile `dev`/`local` đang bật, `APP_MAIL_LOG_OTP=true` được đặt rõ ràng, và SMTP credentials chưa được cấu hình thì backend mới ghi thông tin OTP theo nhãn `[DEV ONLY]`; ngoài các profile này, SMTP credentials thật và hợp lệ là bắt buộc. Microsoft 365 có thể tắt SMTP AUTH theo tenant/policy, nên quản trị viên cần xác nhận phương thức SMTP được phép trước khi dùng.

## Quy ước commit

Commit theo Conventional Commits:
`feat:`, `fix:`, `docs:`, `style:`, `refactor:`, `test:`, `chore:` — mô tả ngắn gọn, rõ ràng.
Mọi commit đều được duyệt trước khi push.
