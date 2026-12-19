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

## Quy ước commit

Commit theo Conventional Commits:
`feat:`, `fix:`, `docs:`, `style:`, `refactor:`, `test:`, `chore:` — mô tả ngắn gọn, rõ ràng.
Mọi commit đều được duyệt trước khi push.
