# Kịch bản Kiểm thử Đầu – Cuối (E2E Test Checklist) — Auction System

## 1. Môi trường & Chuẩn bị chạy thử
- **Môi trường:** JDK 17+, Maven 3.8+, cổng mạng mặc định `8888` trống.
- **Kiểm tra build trước khi chạy:**
  ```bash
  mvn clean verify checkstyle:check